package com.OrderPulse;

import com.OrderPulse.Payment.Service.PaymentWebhookService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Boots real embedded Tomcat on a random port and exercises endpoints over live HTTP.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class LiveHttpAllApisSmokeTest {

    private static final String WEBHOOK_SECRET = "whsec_aiopen_r2_test";

    @LocalServerPort
    private int port;

    private final HttpClient http = HttpClient.newHttpClient();
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void allApisRespondProperlyOverRealHttp() throws Exception {
        String base = "http://localhost:" + port;

        // 1. Health & OpenAPI Docs
        HttpResponse<String> health = send("GET", base + "/health", null, null);
        assertEquals(200, health.statusCode());

        HttpResponse<String> docs = send("GET", base + "/docs", null, null);
        assertEquals(200, docs.statusCode());
        assertTrue(docs.body().contains("swagger-ui"));

        HttpResponse<String> spec = send("GET", base + "/v3/api-docs", null, null);
        assertEquals(200, spec.statusCode());
        assertTrue(spec.body().contains("/api/dispatch/surge"));
        assertTrue(spec.body().contains("/api/support/ask"));
        assertTrue(spec.body().contains("/api/admin/ai/insights"));

        // 2. Eval actors hook
        HttpResponse<String> actorsRes = send("POST", base + "/api/eval/actors", """
                {"riders":2,"restaurants":1,"customers":1,"near":{"lat":12.9716,"lng":77.5946},"rider_capacity":2}
                """, null);
        assertEquals(200, actorsRes.statusCode());
        JsonNode actors = mapper.readTree(actorsRes.body());
        String restId = actors.get("restaurants").get(0).get("id").asString();
        String restToken = actors.get("restaurants").get(0).get("token").asString();
        String custToken = actors.get("customers").get(0).get("token").asString();

        // 3. Surge endpoint (live authenticated HTTP check)
        HttpResponse<String> surgeRes = send("GET", base + "/api/dispatch/surge", null, custToken);
        assertEquals(200, surgeRes.statusCode());
        JsonNode surge = mapper.readTree(surgeRes.body());
        assertTrue(surge.get("surgeMultiplier").asDouble() >= 1.0);

        // 4. Browse restaurant & menu
        HttpResponse<String> menuRes = send("GET", base + "/api/restaurants/" + restId + "/menu", null, custToken);
        assertEquals(200, menuRes.statusCode());
        String menuItemId = mapper.readTree(menuRes.body()).get(0).get("id").asString();

        // 5. Create order using snake_case aliases + Idempotency-Key
        String idemKey = "http-smoke-" + UUID.randomUUID();
        String orderBody = """
                {
                  "restaurant_id": "%s",
                  "items": [{"menu_item_id": "%s", "quantity": 2}],
                  "delivery_address": "55 MG Road",
                  "delivery_latitude": 12.9750,
                  "delivery_longitude": 77.6050
                }
                """.formatted(restId, menuItemId);

        HttpResponse<String> createdRes = sendWithHeaders("POST", base + "/api/orders", orderBody,
                custToken, "Idempotency-Key", idemKey);
        assertEquals(201, createdRes.statusCode());
        JsonNode order = mapper.readTree(createdRes.body());
        String orderId = order.get("id").asString();
        assertEquals("PLACED", order.get("status").asString());
        assertEquals(398.0, order.get("total").asDouble());

        // Replay returns 200 with exact same order id
        HttpResponse<String> replayRes = sendWithHeaders("POST", base + "/api/orders", orderBody,
                custToken, "Idempotency-Key", idemKey);
        assertEquals(200, replayRes.statusCode());
        assertEquals(orderId, mapper.readTree(replayRes.body()).get("id").asString());

        // List orders & get order
        assertEquals(200, send("GET", base + "/api/orders", null, custToken).statusCode());
        assertEquals(200, send("GET", base + "/api/orders/" + orderId, null, custToken).statusCode());

        // 6. Payment webhook (signed over exact raw body)
        String webhookBody = """
                {"id":"evt_%s","type":"payment.succeeded","data":{"order_id":"%s","amount":398.00}}
                """.formatted(UUID.randomUUID(), orderId).trim();
        long ts = Instant.now().getEpochSecond();
        String sig = "t=" + ts + ",v1=" + PaymentWebhookService.computeHmacHex(WEBHOOK_SECRET, ts + "." + webhookBody);

        HttpResponse<String> forged = sendWithHeaders("POST", base + "/api/payments/webhook", webhookBody,
                null, "X-Signature", "t=" + ts + ",v1=badbeef");
        assertEquals(401, forged.statusCode());

        HttpResponse<String> paid = sendWithHeaders("POST", base + "/api/payments/webhook", webhookBody,
                null, "X-Signature", sig);
        assertEquals(200, paid.statusCode());
        assertEquals("processed", mapper.readTree(paid.body()).get("status").asString());

        HttpResponse<String> dupWebhook = sendWithHeaders("POST", base + "/api/payments/webhook", webhookBody,
                null, "X-Signature", sig);
        assertEquals(200, dupWebhook.statusCode());
        assertEquals("duplicate", mapper.readTree(dupWebhook.body()).get("status").asString());

        // 7. Advance order ACCEPTED -> READY (triggers async dispatch worker!)
        assertEquals(200, send("POST", base + "/api/orders/" + orderId + "/status",
                "{\"status\":\"ACCEPTED\"}", restToken).statusCode());
        assertEquals(200, send("POST", base + "/api/orders/" + orderId + "/status",
                "{\"status\":\"READY\"}", restToken).statusCode());

        // 8. Poll rider offers for exact contract {"offers": [{"offer_id", "order_id"}]}
        String matchedRiderId = null;
        String matchedRiderToken = null;
        String offerId = null;
        long deadline = System.currentTimeMillis() + 5000;
        while (offerId == null && System.currentTimeMillis() < deadline) {
            for (int i = 0; i < actors.get("riders").size(); i++) {
                String rid = actors.get("riders").get(i).get("id").asString();
                String rtok = actors.get("riders").get(i).get("token").asString();
                HttpResponse<String> offRes = send("GET", base + "/api/riders/" + rid + "/offers", null, rtok);
                assertEquals(200, offRes.statusCode());
                JsonNode offers = mapper.readTree(offRes.body()).get("offers");
                for (JsonNode o : offers) {
                    if (orderId.equals(o.get("order_id").asString())) {
                        offerId = o.get("offer_id").asString();
                        matchedRiderId = rid;
                        matchedRiderToken = rtok;
                        break;
                    }
                }
            }
            if (offerId == null) {
                Thread.sleep(100);
            }
        }
        assertNotNull(offerId, "Expected async dispatch offer over live HTTP");

        // 9. Accept offer & ping rider location
        HttpResponse<String> acceptRes = send("POST",
                base + "/api/riders/" + matchedRiderId + "/offers/" + offerId + "/accept", null, matchedRiderToken);
        assertEquals(200, acceptRes.statusCode());
        JsonNode accepted = mapper.readTree(acceptRes.body());
        assertEquals("ACCEPTED", accepted.get("offerStatus").asString());
        assertTrue(accepted.has("batched"));
        assertTrue(accepted.has("surgeMultiplier"));

        assertEquals(200, send("POST", base + "/api/riders/" + matchedRiderId + "/location",
                "{\"latitude\":12.9725,\"longitude\":77.5960}", matchedRiderToken).statusCode());

        // 10. AI Support ask & history over real HTTP
        HttpResponse<String> supportRes = send("POST", base + "/api/support/ask",
                "{\"orderId\":\"" + orderId + "\",\"question\":\"Where is my order?\"}", custToken);
        assertEquals(200, supportRes.statusCode());
        JsonNode support = mapper.readTree(supportRes.body());
        assertEquals("READY", support.get("orderStatus").asString());
        assertEquals(6, support.get("toolCalls").size());

        HttpResponse<String> historyRes = send("GET", base + "/api/support/history", null, custToken);
        assertEquals(200, historyRes.statusCode());
        assertTrue(mapper.readTree(historyRes.body()).get("content").size() >= 1);

        // 11. Complete order PICKED_UP -> DELIVERED
        assertEquals(200, send("POST", base + "/api/orders/" + orderId + "/status",
                "{\"status\":\"PICKED_UP\"}", matchedRiderToken).statusCode());
        assertEquals(200, send("POST", base + "/api/orders/" + orderId + "/status",
                "{\"status\":\"DELIVERED\"}", matchedRiderToken).statusCode());
        assertEquals(200, send("GET", base + "/api/orders/" + orderId + "/history", null, custToken).statusCode());

        // 12. Admin AI blocked for CUSTOMER (403)
        assertEquals(403, send("GET", base + "/api/admin/ai/insights", null, custToken).statusCode());
    }

    private HttpResponse<String> send(String method, String url, String body, String bearerToken) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
                .header("Content-Type", "application/json");
        if (bearerToken != null) {
            builder.header("Authorization", "Bearer " + bearerToken);
        }
        HttpRequest.BodyPublisher publisher = body == null
                ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(body);
        builder.method(method, publisher);
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> sendWithHeaders(
            String method,
            String url,
            String body,
            String bearerToken,
            String extraKey,
            String extraVal
    ) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
                .header("Content-Type", "application/json")
                .header(extraKey, extraVal);
        if (bearerToken != null) {
            builder.header("Authorization", "Bearer " + bearerToken);
        }
        builder.method(method, HttpRequest.BodyPublishers.ofString(body));
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }
}
