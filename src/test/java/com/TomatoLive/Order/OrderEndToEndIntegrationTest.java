package com.TomatoLive.Order;

import com.TomatoLive.Auth.Repository.AuthAuditLogRepository;
import com.TomatoLive.Auth.Repository.RefreshTokenRepository;
import com.TomatoLive.Auth.Repository.RevokedAccessTokenRepository;
import com.TomatoLive.Order.Repository.OrderItemRepository;
import com.TomatoLive.Order.Repository.OrderRepository;
import com.TomatoLive.Order.Repository.OrderStatusHistoryRepository;
import com.TomatoLive.Order.Service.OrderService;
import com.TomatoLive.Restaurant.Repository.MenuItemRepository;
import com.TomatoLive.Restaurant.Repository.RestaurantRepository;
import com.TomatoLive.User.Repository.UserAddressRepository;
import com.TomatoLive.User.Repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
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

import java.math.BigDecimal;
import java.util.UUID;

import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class OrderEndToEndIntegrationTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private OrderService orderService;
    @Autowired
    private OrderStatusHistoryRepository historyRepository;
    @Autowired
    private OrderItemRepository orderItemRepository;
    @Autowired
    private OrderRepository orderRepository;
    @Autowired
    private MenuItemRepository menuItemRepository;
    @Autowired
    private RestaurantRepository restaurantRepository;
    @Autowired
    private UserAddressRepository userAddressRepository;
    @Autowired
    private RefreshTokenRepository refreshTokenRepository;
    @Autowired
    private RevokedAccessTokenRepository revokedAccessTokenRepository;
    @Autowired
    private AuthAuditLogRepository authAuditLogRepository;
    @Autowired
    private UserRepository userRepository;

    @BeforeEach
    void clean() {
        historyRepository.deleteAll();
        orderItemRepository.deleteAll();
        orderRepository.deleteAll();
        menuItemRepository.deleteAll();
        restaurantRepository.deleteAll();
        userAddressRepository.deleteAll();
        refreshTokenRepository.deleteAll();
        revokedAccessTokenRepository.deleteAll();
        authAuditLogRepository.deleteAll();
        userRepository.deleteAll();
    }

    @Test
    void fullOrderLifecycleIdempotencyAndPaymentGatingWork() throws Exception {
        JsonNode customer = register("Alice", "alice-o@example.com", "CUSTOMER");
        JsonNode owner = register("Chef", "chef-o@example.com", "RESTAURANT");
        JsonNode rider = register("Rider", "rider-o@example.com", "RIDER");
        JsonNode otherRider = register("Other Rider", "rider2-o@example.com", "RIDER");

        String customerToken = customer.get("accessToken").asString();
        String ownerToken = owner.get("accessToken").asString();
        String riderToken = rider.get("accessToken").asString();
        String otherRiderToken = otherRider.get("accessToken").asString();
        UUID riderId = UUID.fromString(rider.get("user").get("id").asString());

        // Setup restaurant and menu item
        MvcResult restRes = mockMvc.perform(post("/api/restaurants")
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Tomato Kitchen","addressLine1":"10 MG Road","city":"Bengaluru","latitude":12.9716,"longitude":77.5946,"avgPrepTimeMinutes":15}
                                """))
                .andExpect(status().isCreated())
                .andReturn();
        String restaurantId = objectMapper.readTree(restRes.getResponse().getContentAsString()).get("id").asString();

        MvcResult itemRes = mockMvc.perform(post("/api/restaurants/{id}/menu", restaurantId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Margherita Pizza","price":300.00,"veg":true}
                                """))
                .andExpect(status().isCreated())
                .andReturn();
        String itemId = objectMapper.readTree(itemRes.getResponse().getContentAsString()).get("id").asString();

        String createBody = """
                {
                  "restaurantId": "%s",
                  "items": [{"menuItemId": "%s", "quantity": 2}],
                  "deliveryAddress": "42 Indiranagar, Bengaluru",
                  "deliveryLatitude": 12.9784,
                  "deliveryLongitude": 77.6408
                }
                """.formatted(restaurantId, itemId);

        // Missing Idempotency-Key -> 400
        mockMvc.perform(post("/api/orders")
                        .header(HttpHeaders.AUTHORIZATION, bearer(customerToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MISSING_HEADER"));

        // Create order -> 201 with id, status, total
        MvcResult createdRes = mockMvc.perform(post("/api/orders")
                        .header(HttpHeaders.AUTHORIZATION, bearer(customerToken))
                        .header("Idempotency-Key", "idem-order-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.status").value("PLACED"))
                .andExpect(jsonPath("$.total").value(600.0))
                .andReturn();
        String orderId = objectMapper.readTree(createdRes.getResponse().getContentAsString()).get("id").asString();

        // Replay with same Idempotency-Key -> 200 with exact same order, no duplicate row
        mockMvc.perform(post("/api/orders")
                        .header(HttpHeaders.AUTHORIZATION, bearer(customerToken))
                        .header("Idempotency-Key", "idem-order-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(orderId));
        assertEquals(1, orderRepository.count());

        // Accept before payment -> 409 PAYMENT_REQUIRED
        mockMvc.perform(post("/api/orders/{id}/status", orderId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"ACCEPTED"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PAYMENT_REQUIRED"));

        // Simulate payment webhook succeeding
        orderService.markPaymentSucceeded(UUID.fromString(orderId), new BigDecimal("600.00"));

        // Owner accepts order -> ACCEPTED
        mockMvc.perform(post("/api/orders/{id}/status", orderId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"ACCEPTED"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"));

        // Illegal skip ACCEPTED -> DELIVERED -> 409
        mockMvc.perform(post("/api/orders/{id}/status", orderId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"DELIVERED"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE_TRANSITION"));

        // Customer cannot mark READY -> 403
        mockMvc.perform(post("/api/orders/{id}/status", orderId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(customerToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"READY"}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

        // Owner marks READY
        mockMvc.perform(post("/api/orders/{id}/status", orderId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"READY"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READY"));

        // Dispatch assigns rider
        orderService.assignRider(UUID.fromString(orderId), riderId);

        // Wrong rider cannot pick up -> 403
        mockMvc.perform(post("/api/orders/{id}/status", orderId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(otherRiderToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"PICKED_UP"}
                                """))
                .andExpect(status().isForbidden());

        // Assigned rider picks up and delivers
        mockMvc.perform(post("/api/orders/{id}/status", orderId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(riderToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"PICKED_UP"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PICKED_UP"));

        mockMvc.perform(post("/api/orders/{id}/status", orderId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(riderToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"DELIVERED"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DELIVERED"));

        // Terminal state cannot be cancelled -> 409
        mockMvc.perform(post("/api/orders/{id}/status", orderId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(customerToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"CANCELLED","reason":"Changed mind"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE_TRANSITION"));

        // Full history recorded in order
        mockMvc.perform(get("/api/orders/{id}/history", orderId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(customerToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(5)))
                .andExpect(jsonPath("$[0].toStatus").value("PLACED"))
                .andExpect(jsonPath("$[1].toStatus").value("ACCEPTED"))
                .andExpect(jsonPath("$[2].toStatus").value("READY"))
                .andExpect(jsonPath("$[3].toStatus").value("PICKED_UP"))
                .andExpect(jsonPath("$[4].toStatus").value("DELIVERED"));

        // Customer cancels a separate PLACED order
        MvcResult secondRes = mockMvc.perform(post("/api/orders")
                        .header(HttpHeaders.AUTHORIZATION, bearer(customerToken))
                        .header("Idempotency-Key", "idem-order-2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isCreated())
                .andReturn();
        String secondOrderId = objectMapper.readTree(secondRes.getResponse().getContentAsString()).get("id").asString();

        mockMvc.perform(post("/api/orders/{id}/status", secondOrderId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(customerToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"CANCELLED","reason":"Ordered by mistake"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.cancelReason").value("Ordered by mistake"));
    }

    private JsonNode register(String name, String email, String role) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fullName":"%s","email":"%s","password":"password123","role":"%s"}
                                """.formatted(name, email, role)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private String bearer(String token) {
        return "Bearer " + token;
    }
}
