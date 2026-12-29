package com.OrderPulse.Common;

import com.OrderPulse.Common.Config.AppProperties;
import com.OrderPulse.Order.Events.OrderStatusChangedEvent;
import com.OrderPulse.Order.Exception.InvalidOrderRequestException;
import com.OrderPulse.Order.Exception.OrderAccessDeniedException;
import com.OrderPulse.Order.Exception.OrderNotFoundException;
import com.OrderPulse.Order.Enums.OrderStatus;
import com.OrderPulse.Payment.Controller.PaymentWebhookController;
import com.OrderPulse.Payment.Service.PaymentWebhookService;
import com.OrderPulse.Dispatch.Repository.DispatchOfferRepository;
import com.OrderPulse.Dispatch.Service.DispatchQueueWorker;
import com.OrderPulse.Dispatch.Service.DispatchService;
import com.OrderPulse.Location.Service.LocationService;
import com.OrderPulse.Order.Repository.OrderRepository;
import com.OrderPulse.Rider.Repository.RiderRepository;
import com.OrderPulse.Tracking.Controller.TrackingController;
import com.OrderPulse.Tracking.Service.TrackingService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class ContractEdgeCasesTest {

    @Mock private TrackingService trackingService;
    @Mock private PaymentWebhookService paymentWebhookService;
    @Mock private DispatchOfferRepository offerRepository;
    @Mock private OrderRepository orderRepository;
    @Mock private RiderRepository riderRepository;
    @Mock private LocationService locationService;
    @Mock private DispatchQueueWorker dispatchQueueWorker;
    @Mock private ApplicationEventPublisher eventPublisher;

    @Test
    void trackingStreamUsesConsistentErrorFormatForMissingAndForbiddenOrders() throws Exception {
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new TrackingController(trackingService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
        UUID orderId = UUID.randomUUID();

        when(trackingService.subscribe(any(), eq(orderId)))
                .thenThrow(new OrderNotFoundException(orderId));
        mvc.perform(get("/api/orders/{id}/track", orderId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ORDER_NOT_FOUND"))
                .andExpect(jsonPath("$.path").value("/api/orders/" + orderId + "/track"));

        when(trackingService.subscribe(any(), eq(orderId)))
                .thenThrow(new OrderAccessDeniedException("not your order"));
        mvc.perform(get("/api/orders/{id}/track", orderId))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

        mvc.perform(post("/api/orders/{id}/track", orderId))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));
    }

    @Test
    void paymentWebhookReturns400WhenAmountDoesNotMatchOrderTotal() throws Exception {
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new PaymentWebhookController(paymentWebhookService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();

        when(paymentWebhookService.processEvent(any()))
                .thenThrow(new InvalidOrderRequestException("Payment amount does not match order total"));

        mvc.perform(post("/api/payments/webhook")
                        .header("X-Signature", "t=1700000000,v1=abc")
                        .contentType("application/json")
                        .content("{\"id\":\"evt_1\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":\""
                                + UUID.randomUUID() + "\",\"amount\":10.00}}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_WEBHOOK_PAYLOAD"));
    }

    @Test
    void cancellationSupersedesPendingOffers() {
        DispatchService service = new DispatchService(
                offerRepository, orderRepository, riderRepository,
                locationService, dispatchQueueWorker, eventPublisher, new AppProperties()
        );
        UUID orderId = UUID.randomUUID();
        Instant now = Instant.now();

        service.onOrderStatusChanged(new OrderStatusChangedEvent(orderId, OrderStatus.READY, OrderStatus.CANCELLED, null, now));

        verify(offerRepository).supersedePendingOffers(orderId, now);
    }
}
