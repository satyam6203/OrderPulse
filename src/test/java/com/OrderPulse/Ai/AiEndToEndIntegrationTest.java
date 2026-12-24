package com.OrderPulse.Ai;

import com.OrderPulse.Ai.Repository.DelayAnalysisRepository;
import com.OrderPulse.Ai.Repository.SupportConversationRepository;
import com.OrderPulse.Auth.Service.JwtService;
import com.OrderPulse.Order.Enums.OrderPaymentStatus;
import com.OrderPulse.Order.Enums.OrderStatus;
import com.OrderPulse.Order.Models.Order;
import com.OrderPulse.Order.Repository.OrderRepository;
import com.OrderPulse.Restaurant.Enums.RestaurantStatus;
import com.OrderPulse.Restaurant.Models.Restaurant;
import com.OrderPulse.Restaurant.Repository.RestaurantRepository;
import com.OrderPulse.User.Enums.Role;
import com.OrderPulse.User.Enums.UserStatus;
import com.OrderPulse.User.Models.User;
import com.OrderPulse.User.Repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class AiEndToEndIntegrationTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JwtService jwtService;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private RestaurantRepository restaurantRepository;
    @Autowired
    private OrderRepository orderRepository;
    @Autowired
    private DelayAnalysisRepository delayAnalysisRepository;
    @Autowired
    private SupportConversationRepository supportHistoryRepository;

    @Test
    void supportHistoryAdminInsightsAndDuplicateDelayPreventionWork() throws Exception {
        User customer = saveUser(Role.CUSTOMER);
        User otherCustomer = saveUser(Role.CUSTOMER);
        User owner = saveUser(Role.RESTAURANT);
        User admin = saveUser(Role.ADMIN);

        String customerToken = "Bearer " + jwtService.issueAccessToken(customer).token();
        String otherToken = "Bearer " + jwtService.issueAccessToken(otherCustomer).token();
        String adminToken = "Bearer " + jwtService.issueAccessToken(admin).token();

        Restaurant restaurant = restaurantRepository.save(Restaurant.builder()
                .owner(owner).name("AI Kitchen").addressLine1("1 Main")
                .city("Bengaluru").latitude(12.97).longitude(77.59)
                .status(RestaurantStatus.OPEN).avgPrepTimeMinutes(10).build());

        Order order = orderRepository.save(Order.builder()
                .customer(customer).restaurant(restaurant)
                .idempotencyKey("ai-" + UUID.randomUUID())
                .status(OrderStatus.READY).paymentStatus(OrderPaymentStatus.SUCCEEDED)
                .subtotal(new BigDecimal("250.00")).deliveryFee(BigDecimal.ZERO).total(new BigDecimal("250.00"))
                .deliveryAddress("Addr").deliveryLatitude(12.98).deliveryLongitude(77.60)
                .placedAt(Instant.now().minusSeconds(1800))
                .acceptedAt(Instant.now().minusSeconds(1500))
                .readyAt(Instant.now().minusSeconds(60))
                .build());

        // 1. Customer asks about own order -> 200 grounded with all 6 tools
        mockMvc.perform(post("/api/support/ask")
                        .header(HttpHeaders.AUTHORIZATION, customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"orderId":"%s","question":"Where is my order and why is it delayed?"}
                                """.formatted(order.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderStatus").value("READY"))
                .andExpect(jsonPath("$.source").value("LIVE_ORDER_DATA"))
                .andExpect(jsonPath("$.toolCalls.length()").value(6))
                .andExpect(jsonPath("$.answer").value(containsString("READY")));

        // 2. Support history saved for authenticated customer
        mockMvc.perform(get("/api/support/history")
                        .header(HttpHeaders.AUTHORIZATION, customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].orderId").value(order.getId().toString()));

        // 3. Another customer cannot view order via support -> 403
        mockMvc.perform(post("/api/support/ask")
                        .header(HttpHeaders.AUTHORIZATION, otherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"orderId":"%s","question":"Where is my order?"}
                                """.formatted(order.getId())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

        // 4. Customer cannot access admin AI endpoints -> 403
        mockMvc.perform(get("/api/admin/ai/insights")
                        .header(HttpHeaders.AUTHORIZATION, customerToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

        mockMvc.perform(post("/api/admin/ai/ask")
                        .header(HttpHeaders.AUTHORIZATION, customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"question":"How many orders are delayed?"}
                                """))
                .andExpect(status().isForbidden());

        // 5. Admin triggers delay analysis twice with same eventRef -> deduplicated!
        mockMvc.perform(post("/api/admin/ai/analyze/{orderId}", order.getId())
                        .param("eventRef", "TEST_EVENT_1")
                        .header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.delayDetected").value(true))
                .andExpect(jsonPath("$.reason").value("RESTAURANT_DELAY"));

        mockMvc.perform(post("/api/admin/ai/analyze/{orderId}", order.getId())
                        .param("eventRef", "TEST_EVENT_1")
                        .header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reason").value("RESTAURANT_DELAY"));

        long savedForEvent = delayAnalysisRepository.findByOrderIdOrderByAnalyzedAtDesc(order.getId()).stream()
                .filter(d -> "TEST_EVENT_1".equals(d.getEventReference()))
                .count();
        assertEquals(1, savedForEvent, "Duplicate delay analysis for same eventRef must be prevented");

        // 6. Admin queries insights, delays, and AI ask
        mockMvc.perform(get("/api/admin/ai/delays")
                        .header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isArray());

        mockMvc.perform(get("/api/admin/ai/insights")
                        .header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalOrders").isNumber())
                .andExpect(jsonPath("$.mostCommonDelayReasonToday").exists());

        mockMvc.perform(post("/api/admin/ai/ask")
                        .header(HttpHeaders.AUTHORIZATION, adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"question":"Which restaurants have the most delivery delays?"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.grounded").value(true))
                .andExpect(jsonPath("$.metrics.totalOrders").isNumber());

        // Cleanup sanity check
        assertEquals(1, supportHistoryRepository.findByUserIdOrderByCreatedAtDesc(customer.getId(),
                org.springframework.data.domain.PageRequest.of(0, 10)).getTotalElements());
    }

    private User saveUser(Role role) {
        String id = UUID.randomUUID().toString();
        return userRepository.save(User.builder()
                .fullName(role.name() + " " + id.substring(0, 5))
                .email(role.name().toLowerCase() + "-" + id + "@ai-test.local")
                .passwordHash("hashed")
                .role(role)
                .status(UserStatus.ACTIVE)
                .build());
    }
}
