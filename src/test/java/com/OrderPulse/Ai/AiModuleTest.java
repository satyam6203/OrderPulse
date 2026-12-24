package com.OrderPulse.Ai;

import com.OrderPulse.Ai.Config.AiProperties;
import com.OrderPulse.Ai.DTO.DelayAnalysisRequest;
import com.OrderPulse.Ai.DTO.SupportRequest;
import com.OrderPulse.Ai.DTO.SupportResponse;
import com.OrderPulse.Ai.Entity.DelayReason;
import com.OrderPulse.Ai.Repository.DelayAnalysisRepository;
import com.OrderPulse.Ai.Repository.SupportConversationRepository;
import com.OrderPulse.Ai.Service.AiSupportService;
import com.OrderPulse.Ai.Service.DelayAnalysisService;
import com.OrderPulse.Ai.Tools.DispatchTools;
import com.OrderPulse.Ai.Tools.OrderTools;
import com.OrderPulse.Ai.Tools.PaymentTools;
import com.OrderPulse.Ai.Tools.RestaurantTools;
import com.OrderPulse.Ai.Tools.TrackingTools;
import com.OrderPulse.Auth.DTO.AuthenticatedUser;
import com.OrderPulse.Dispatch.Repository.DispatchOfferRepository;
import com.OrderPulse.Location.Service.LocationService;
import com.OrderPulse.Order.Enums.OrderPaymentStatus;
import com.OrderPulse.Order.Enums.OrderStatus;
import com.OrderPulse.Order.Exception.OrderAccessDeniedException;
import com.OrderPulse.Order.Models.Order;
import com.OrderPulse.Order.Repository.OrderRepository;
import com.OrderPulse.Restaurant.Enums.RestaurantStatus;
import com.OrderPulse.Restaurant.Models.Restaurant;
import com.OrderPulse.User.Enums.Role;
import com.OrderPulse.User.Enums.UserStatus;
import com.OrderPulse.User.Models.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.ObjectProvider;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AiModuleTest {

    @Mock
    private OrderRepository orderRepository;
    @Mock
    private SupportConversationRepository historyRepository;
    @Mock
    private DelayAnalysisRepository delayAnalysisRepository;
    @Mock
    private DispatchOfferRepository offerRepository;
    @Mock
    private LocationService locationService;
    @Mock
    private OrderTools orderTools;
    @Mock
    private RestaurantTools restaurantTools;
    @Mock
    private TrackingTools trackingTools;
    @Mock
    private DispatchTools dispatchTools;
    @Mock
    private PaymentTools paymentTools;
    @Mock
    private ObjectProvider<ChatClient> chatClientProvider;

    private AiProperties aiProperties;
    private AiSupportService aiSupportService;
    private DelayAnalysisService delayAnalysisService;

    private User customer;
    private User otherCustomer;
    private Order order;

    @BeforeEach
    void setUp() {
        aiProperties = new AiProperties();
        aiProperties.setEnabled(false);
        aiProperties.setTimeoutSeconds(1);
        aiProperties.setMaxRetries(0);

        aiSupportService = new AiSupportService(
                orderRepository, historyRepository,
                orderTools, restaurantTools, trackingTools, dispatchTools, paymentTools,
                aiProperties, chatClientProvider
        );

        delayAnalysisService = new DelayAnalysisService(
                delayAnalysisRepository, orderRepository, offerRepository,
                locationService, aiProperties, chatClientProvider, new ObjectMapper()
        );

        customer = User.builder()
                .id(UUID.randomUUID()).fullName("Alice").email("alice@test.local")
                .passwordHash("h").role(Role.CUSTOMER).status(UserStatus.ACTIVE).build();
        otherCustomer = User.builder()
                .id(UUID.randomUUID()).fullName("Bob").email("bob@test.local")
                .passwordHash("h").role(Role.CUSTOMER).status(UserStatus.ACTIVE).build();
        User owner = User.builder()
                .id(UUID.randomUUID()).fullName("Owner").email("owner@test.local")
                .passwordHash("h").role(Role.RESTAURANT).status(UserStatus.ACTIVE).build();
        Restaurant restaurant = Restaurant.builder()
                .id(UUID.randomUUID()).owner(owner).name("Tomato Kitchen")
                .addressLine1("10 Main").city("City").latitude(12.97).longitude(77.59)
                .status(RestaurantStatus.OPEN).avgPrepTimeMinutes(10).build();
        order = Order.builder()
                .id(UUID.randomUUID()).customer(customer).restaurant(restaurant)
                .idempotencyKey("k1").status(OrderStatus.READY).paymentStatus(OrderPaymentStatus.SUCCEEDED)
                .subtotal(new BigDecimal("100.00")).deliveryFee(BigDecimal.ZERO).total(new BigDecimal("100.00"))
                .deliveryAddress("Addr").deliveryLatitude(12.98).deliveryLongitude(77.60)
                .placedAt(Instant.now().minusSeconds(1800))
                .acceptedAt(Instant.now().minusSeconds(1500))
                .readyAt(Instant.now().minusSeconds(60))
                .build();
    }

    @Test
    void supportRejectsAnotherCustomersOrder() {
        when(orderRepository.findById(order.getId())).thenReturn(Optional.of(order));
        AuthenticatedUser attacker = new AuthenticatedUser(otherCustomer.getId(), Role.CUSTOMER, "j1", Instant.now().plusSeconds(300));

        assertThrows(OrderAccessDeniedException.class,
                () -> aiSupportService.ask(attacker, new SupportRequest(order.getId(), "Where is my order?")));
    }

    @Test
    void supportReportsMissingRiderLocationExplicitly() {
        order.setRiderId(UUID.randomUUID());
        when(orderRepository.findById(order.getId())).thenReturn(Optional.of(order));
        when(orderTools.getOrderDetails(any(), any())).thenReturn(Map.of("found", true, "status", "READY"));
        when(restaurantTools.getRestaurantStatus(any(), any())).thenReturn(Map.of("found", true, "foodPrepared", true, "expectedPrepTimeMinutes", 10, "actualPrepTimeMinutes", 24));
        when(dispatchTools.getDispatchStatus(any(), any())).thenReturn(Map.of("found", true, "riderAssigned", true));
        when(paymentTools.getPaymentStatus(any(), any())).thenReturn(Map.of("found", true, "paymentStatus", "SUCCEEDED"));
        when(trackingTools.getRiderLocation(any(), any())).thenReturn(Map.of("found", true, "available", false, "online", false));
        when(trackingTools.getOrderETA(any(), any())).thenReturn(Map.of("found", true, "etaMinutes", 12));

        AuthenticatedUser actor = new AuthenticatedUser(customer.getId(), Role.CUSTOMER, "j2", Instant.now().plusSeconds(300));
        SupportResponse response = aiSupportService.ask(actor, new SupportRequest(order.getId(), "Where is my delivery rider?"));

        assertEquals("READY", response.orderStatus());
        assertEquals("RESTAURANT_DELAY", response.delayReason());
        assertTrue(response.answer().toLowerCase().contains("unavailable"));
        assertEquals(6, response.toolCalls().size());
    }

    @Test
    void supportFallsBackGracefullyOnAiProviderTimeout() {
        aiProperties.setEnabled(true);
        aiProperties.setApiKey("gemini-test-fake-key");
        aiProperties.setTimeoutSeconds(1);

        ChatClient mockClient = mock(ChatClient.class);
        when(chatClientProvider.getIfAvailable()).thenReturn(mockClient);
        when(mockClient.prompt()).thenThrow(new RuntimeException("Simulated provider timeout"));

        when(orderRepository.findById(order.getId())).thenReturn(Optional.of(order));
        when(orderTools.getOrderDetails(any(), any())).thenReturn(Map.of("found", true, "status", "READY"));
        when(restaurantTools.getRestaurantStatus(any(), any())).thenReturn(Map.of("found", true, "foodPrepared", true));
        when(dispatchTools.getDispatchStatus(any(), any())).thenReturn(Map.of("found", true, "riderAssigned", false));
        when(paymentTools.getPaymentStatus(any(), any())).thenReturn(Map.of("found", true, "paymentStatus", "SUCCEEDED"));
        when(trackingTools.getRiderLocation(any(), any())).thenReturn(Map.of("found", true, "available", false));
        when(trackingTools.getOrderETA(any(), any())).thenReturn(Map.of("found", true, "etaMinutes", 15));

        AuthenticatedUser actor = new AuthenticatedUser(customer.getId(), Role.CUSTOMER, "j3", Instant.now().plusSeconds(300));
        SupportResponse response = aiSupportService.ask(actor, new SupportRequest(order.getId(), "Where is my order?"));

        assertEquals("LIVE_ORDER_DATA_FALLBACK", response.source());
        assertEquals("READY", response.orderStatus());
        assertTrue(response.grounded());
    }

    @Test
    void delayClassifierHandlesAllReasonsAndUnknown() {
        DelayAnalysisService.Classification restaurantDelay = delayAnalysisService.classifyDeterministically(
                new DelayAnalysisRequest(UUID.randomUUID(), "e1", "READY", 25L, 10, false, true, 0, 1, 0, 25, 1)
        );
        assertTrue(restaurantDelay.delayDetected());
        assertEquals(DelayReason.RESTAURANT_DELAY, restaurantDelay.reason());

        DelayAnalysisService.Classification staleLoc = delayAnalysisService.classifyDeterministically(
                new DelayAnalysisRequest(UUID.randomUUID(), "e2", "PICKED_UP", 10L, 15, true, false, 0, 2, 5, 25, 1)
        );
        assertEquals(DelayReason.LOCATION_STALE, staleLoc.reason());

        DelayAnalysisService.Classification riderUnavailable = delayAnalysisService.classifyDeterministically(
                new DelayAnalysisRequest(UUID.randomUUID(), "e3", "READY", 10L, 15, false, false, 0, 5, 0, 25, 1)
        );
        assertEquals(DelayReason.RIDER_UNAVAILABLE, riderUnavailable.reason());

        DelayAnalysisService.Classification dispatchDelay = delayAnalysisService.classifyDeterministically(
                new DelayAnalysisRequest(UUID.randomUUID(), "e4", "READY", 10L, 15, false, false, 2, 2, 0, 25, 1)
        );
        assertEquals(DelayReason.DISPATCH_DELAY, dispatchDelay.reason());

        DelayAnalysisService.Classification highDemand = delayAnalysisService.classifyDeterministically(
                new DelayAnalysisRequest(UUID.randomUUID(), "e5", "READY", 10L, 15, false, false, 0, 1, 0, 25, 15)
        );
        assertEquals(DelayReason.HIGH_DEMAND, highDemand.reason());

        DelayAnalysisService.Classification traffic = delayAnalysisService.classifyDeterministically(
                new DelayAnalysisRequest(UUID.randomUUID(), "e6", "PICKED_UP", 10L, 15, true, true, 0, 5, 40, 25, 1)
        );
        assertEquals(DelayReason.POSSIBLE_TRAFFIC, traffic.reason());

        DelayAnalysisService.Classification unknown = delayAnalysisService.classifyDeterministically(
                new DelayAnalysisRequest(UUID.randomUUID(), "e7", "PLACED", null, null, false, false, 0, 0, 0, 25, 0)
        );
        assertFalse(unknown.delayDetected());
        assertEquals(DelayReason.UNKNOWN, unknown.reason());
    }
}
