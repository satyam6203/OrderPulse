package com.OrderPulse.Common;

import com.OrderPulse.Ai.DTO.SupportRequest;
import com.OrderPulse.Ai.DTO.SupportResponse;
import com.OrderPulse.Ai.Repository.SupportConversationRepository;
import com.OrderPulse.Ai.Service.AiSupportService;
import com.OrderPulse.Ai.Tools.DispatchTools;
import com.OrderPulse.Ai.Tools.OrderTools;
import com.OrderPulse.Ai.Tools.PaymentTools;
import com.OrderPulse.Ai.Tools.RestaurantTools;
import com.OrderPulse.Ai.Tools.TrackingTools;
import com.OrderPulse.Auth.DTO.AuthenticatedUser;
import com.OrderPulse.Common.Config.AppProperties;
import com.OrderPulse.Order.Exception.InvalidOrderRequestException;
import com.OrderPulse.Order.Models.Order;
import com.OrderPulse.Order.Repository.OrderRepository;
import com.OrderPulse.Order.Service.OrderService;
import com.OrderPulse.Payment.Repository.PaymentEventRepository;
import com.OrderPulse.Payment.Service.PaymentWebhookService;
import com.OrderPulse.User.Enums.Role;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class Phase4ContractTest {

    @Mock private PaymentEventRepository paymentEventRepository;
    @Mock private OrderService orderService;
    @Mock private OrderRepository orderRepository;
    @Mock private SupportConversationRepository historyRepository;
    @Mock private OrderTools orderTools;
    @Mock private RestaurantTools restaurantTools;
    @Mock private TrackingTools trackingTools;
    @Mock private DispatchTools dispatchTools;
    @Mock private PaymentTools paymentTools;
    @Mock private ObjectProvider<org.springframework.ai.chat.client.ChatClient> chatClientProvider;

    @Test
    void webhookRequiresAmountOnPaymentSucceeded() {
        AppProperties props = new AppProperties();
        props.getPayments().setWebhookSecret("test-secret-value");
        PaymentWebhookService service = new PaymentWebhookService(
                paymentEventRepository, orderService, new ObjectMapper(), props
        );

        String missingAmount = "{\"id\":\"evt_1\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":\""
                + UUID.randomUUID() + "\"}}";

        assertThatThrownBy(() -> service.processEvent(missingAmount))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("data.amount");
        verify(paymentEventRepository, never()).saveAndFlush(any());
    }

    @Test
    void markPaymentSucceededRejectsNullOrMismatchedAmount() {
        UUID orderId = UUID.randomUUID();
        Order order = Order.builder().id(orderId).total(new BigDecimal("250.00")).build();
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(order));

        OrderService realOrderService = new OrderService(
                orderRepository, null, null, null, null, null, null
        );

        assertThatThrownBy(() -> realOrderService.markPaymentSucceeded(orderId, null))
                .isInstanceOf(InvalidOrderRequestException.class);
        assertThatThrownBy(() -> realOrderService.markPaymentSucceeded(orderId, new BigDecimal("199.00")))
                .isInstanceOf(InvalidOrderRequestException.class);
    }

    @Test
    void supportAskWithoutOrderIdHandlesNoActiveOrderWithoutHallucinating() {
        UUID userId = UUID.randomUUID();
        AuthenticatedUser actor = new AuthenticatedUser(userId, Role.CUSTOMER, "jti", Instant.now().plusSeconds(300));
        when(orderRepository.findFirstByCustomerIdAndStatusNotInOrderByPlacedAtDesc(any(), any()))
                .thenReturn(Optional.empty());

        AiSupportService service = new AiSupportService(
                orderRepository, historyRepository, orderTools, restaurantTools,
                trackingTools, dispatchTools, paymentTools, new AppProperties(), chatClientProvider
        );

        SupportResponse resp = service.ask(actor, new SupportRequest(null, "Where is my order?"));

        assertThat(resp.orderId()).isNull();
        assertThat(resp.orderStatus()).isNull();
        assertThat(resp.etaMinutes()).isNull();
        assertThat(resp.delayReason()).isEqualTo("NO_ACTIVE_ORDER");
        assertThat(resp.grounded()).isTrue();
    }

    @Test
    void openApiJsonIsValidAndDocumentsOrderAndMenuSchemas() {
        OpenApiDocsController controller = new OpenApiDocsController();
        JsonNode root = new ObjectMapper().readTree(controller.openApiJson());

        assertThat(root.get("openapi").asString()).isEqualTo("3.0.3");
        assertThat(root.get("paths").has("/api/restaurants/{id}/menu")).isTrue();
        assertThat(root.get("paths").get("/api/orders").get("post").has("requestBody")).isTrue();
        assertThat(root.get("components").get("schemas").has("CreateOrderRequest")).isTrue();
        assertThat(root.get("components").get("schemas").has("OrderResponse")).isTrue();
        assertThat(root.get("components").get("schemas").has("MenuItemResponse")).isTrue();
    }
}
