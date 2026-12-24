package com.OrderPulse;

import com.OrderPulse.Payment.Service.PaymentWebhookService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class TomatoLiveEndToEndTest {

    private static final String WEBHOOK_SECRET = "whsec_aiopen_r2_test";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void fullTomatoLiveContractWorksEndToEnd() throws Exception {
        // 1. OpenAPI docs at /docs and /v3/api-docs
        mockMvc.perform(get("/docs"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("swagger-ui")));

        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.openapi").value("3.0.3"));

        // 2. Eval actors hook matches exact contract
        MvcResult actorsRes = mockMvc.perform(post("/api/eval/actors")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "riders": 2,
                                  "restaurants": 1,
                                  "customers": 1,
                                  "near": {"lat": 12.9716, "lng": 77.5946},
                                  "rider_capacity": 2
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.riders.length()").value(2))
                .andExpect(jsonPath("$.riders[0].capacity").value(2))
                .andExpect(jsonPath("$.restaurants.length()").value(1))
                .andExpect(jsonPath("$.customers.length()").value(1))
                .andReturn();

        JsonNode actors = objectMapper.readTree(actorsRes.getResponse().getContentAsString());
        String riderId = actors.get("riders").get(0).get("id").asString();
        String riderToken = actors.get("riders").get(0).get("token").asString();
        String restaurantId = actors.get("restaurants").get(0).get("id").asString();
        String restaurantToken = actors.get("restaurants").get(0).get("token").asString();
        String customerToken = actors.get("customers").get(0).get("token").asString();

        // Fetch auto-seeded menu item
        MvcResult menuRes = mockMvc.perform(get("/api/restaurants/{id}/menu", restaurantId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(customerToken)))
                .andExpect(status().isOk())
                .andReturn();
        String menuItemId = objectMapper.readTree(menuRes.getResponse().getContentAsString()).get(0).get("id").asString();

        // 3. Create order with Idempotency-Key -> returns id, status, total
        MvcResult orderRes = mockMvc.perform(post("/api/orders")
                        .header(HttpHeaders.AUTHORIZATION, bearer(customerToken))
                        .header("Idempotency-Key", "e2e-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "restaurantId": "%s",
                                  "items": [{"menuItemId": "%s", "quantity": 1}],
                                  "deliveryAddress": "100 Indiranagar",
                                  "deliveryLatitude": 12.9784,
                                  "deliveryLongitude": 77.6408
                                }
                                """.formatted(restaurantId, menuItemId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.status").value("PLACED"))
                .andExpect(jsonPath("$.total").value(199.0))
                .andReturn();
        String orderId = objectMapper.readTree(orderRes.getResponse().getContentAsString()).get("id").asString();

        // 4. Payment webhook security checks
        String webhookBody = """
                {"id":"evt_%s","type":"payment.succeeded","data":{"order_id":"%s","amount":199.00}}
                """.formatted(UUID.randomUUID(), orderId).trim();

        long now = Instant.now().getEpochSecond();
        String badSig = "t=" + now + ",v1=deadbeef";
        mockMvc.perform(post("/api/payments/webhook")
                        .header("X-Signature", badSig)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(webhookBody))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_SIGNATURE"));

        long stale = now - 600;
        String staleSig = "t=" + stale + ",v1=" + PaymentWebhookService.computeHmacHex(WEBHOOK_SECRET, stale + "." + webhookBody);
        mockMvc.perform(post("/api/payments/webhook")
                        .header("X-Signature", staleSig)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(webhookBody))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_SIGNATURE"));

        String validSig = "t=" + now + ",v1=" + PaymentWebhookService.computeHmacHex(WEBHOOK_SECRET, now + "." + webhookBody);
        mockMvc.perform(post("/api/payments/webhook")
                        .header("X-Signature", validSig)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(webhookBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("processed"));

        // Replayed duplicate event ID -> idempotent duplicate response
        mockMvc.perform(post("/api/payments/webhook")
                        .header("X-Signature", validSig)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(webhookBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("duplicate"));

        // 5. Restaurant accepts and marks READY (triggers async dispatch worker!)
        mockMvc.perform(post("/api/orders/{id}/status", orderId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(restaurantToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"ACCEPTED"}
                                """))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/orders/{id}/status", orderId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(restaurantToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"READY"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READY"));

        // 6. Poll GET /api/riders/:id/offers (async worker assigns nearest rider!)
        String offerId = null;
        String matchedRiderId = null;
        String matchedRiderToken = null;
        long deadline = System.currentTimeMillis() + 5000;
        while (offerId == null && System.currentTimeMillis() < deadline) {
            for (int i = 0; i < 2; i++) {
                String rid = actors.get("riders").get(i).get("id").asString();
                String rtok = actors.get("riders").get(i).get("token").asString();
                MvcResult res = mockMvc.perform(get("/api/riders/{id}/offers", rid)
                                .header(HttpHeaders.AUTHORIZATION, bearer(rtok)))
                        .andExpect(status().isOk())
                        .andReturn();
                JsonNode offers = objectMapper.readTree(res.getResponse().getContentAsString()).get("offers");
                if (offers != null && !offers.isEmpty()) {
                    for (JsonNode o : offers) {
                        if (orderId.equals(o.get("order_id").asString())) {
                            offerId = o.get("offer_id").asString();
                            matchedRiderId = rid;
                            matchedRiderToken = rtok;
                            break;
                        }
                    }
                }
            }
            if (offerId == null) {
                Thread.sleep(100);
            }
        }
        assertNotNull(offerId, "Async dispatch worker should have created an offer");

        // 7. Accept offer and send live location ping
        mockMvc.perform(post("/api/riders/{id}/offers/{offerId}/accept", matchedRiderId, offerId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(matchedRiderToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.offerStatus").value("ACCEPTED"));

        mockMvc.perform(post("/api/riders/{id}/location", matchedRiderId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(matchedRiderToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"latitude": 12.9730, "longitude": 77.6000}
                                """))
                .andExpect(status().isOk());

        // 8. Subscribe to live tracking SSE stream
        MvcResult sseRes = mockMvc.perform(get("/api/orders/{id}/track", orderId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(customerToken)))
                .andExpect(status().isOk())
                .andReturn();
        String contentType = sseRes.getResponse().getContentType();
        assertTrue(contentType != null && contentType.contains("text/event-stream"));
        assertTrue(sseRes.getResponse().getContentAsString().contains("snapshot"));

        // 9. AI support returns grounded answer from real tool calls
        mockMvc.perform(post("/api/support/ask")
                        .header(HttpHeaders.AUTHORIZATION, bearer(customerToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"orderId":"%s","question":"Where is my order and why is it late?"}
                                """.formatted(orderId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READY"))
                .andExpect(jsonPath("$.grounded").value(true))
                .andExpect(jsonPath("$.toolCalls.length()").value(greaterThanOrEqualTo(4)))
                .andExpect(jsonPath("$.answer").value(containsString("READY")));

        // Unknown order -> never invents status
        mockMvc.perform(post("/api/support/ask")
                        .header(HttpHeaders.AUTHORIZATION, bearer(customerToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"orderId":"%s","question":"Where is my order?"}
                                """.formatted(UUID.randomUUID())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.delayReason").value("ORDER_NOT_FOUND"))
                .andExpect(jsonPath("$.status").doesNotExist());

        // 10. Complete delivery (releases rider capacity)
        mockMvc.perform(post("/api/orders/{id}/status", orderId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(matchedRiderToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"PICKED_UP"}
                                """))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/orders/{id}/status", orderId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(matchedRiderToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"DELIVERED"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DELIVERED"));

        MvcResult riderProfile = mockMvc.perform(get("/api/riders/{id}", matchedRiderId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(matchedRiderToken)))
                .andExpect(status().isOk())
                .andReturn();
        assertEquals(0, objectMapper.readTree(riderProfile.getResponse().getContentAsString()).get("activeOrderCount").asInt());

        // Keep unused locals clean
        assertNotNull(riderId);
        assertNotNull(riderToken);
    }

    private String bearer(String token) {
        return "Bearer " + token;
    }
}
