package com.TomatoLive.Order.DTO;

import com.TomatoLive.Order.Enums.OrderPaymentStatus;
import com.TomatoLive.Order.Enums.OrderStatus;
import com.TomatoLive.Order.Models.Order;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record OrderResponse(
        UUID id,
        OrderStatus status,
        BigDecimal total,
        BigDecimal subtotal,
        BigDecimal deliveryFee,
        OrderPaymentStatus paymentStatus,
        UUID customerId,
        UUID restaurantId,
        UUID riderId,
        String idempotencyKey,
        String deliveryAddress,
        Double deliveryLatitude,
        Double deliveryLongitude,
        String notes,
        String cancelReason,
        UUID cancelledBy,
        Instant placedAt,
        Instant acceptedAt,
        Instant readyAt,
        Instant pickedUpAt,
        Instant deliveredAt,
        Instant cancelledAt,
        Instant estimatedDeliveryAt,
        List<OrderItemResponse> items,
        Instant updatedAt
) {
    public static OrderResponse from(Order order, List<OrderItemResponse> items) {
        return new OrderResponse(
                order.getId(),
                order.getStatus(),
                order.getTotal(),
                order.getSubtotal(),
                order.getDeliveryFee(),
                order.getPaymentStatus(),
                order.getCustomer().getId(),
                order.getRestaurant().getId(),
                order.getRiderId(),
                order.getIdempotencyKey(),
                order.getDeliveryAddress(),
                order.getDeliveryLatitude(),
                order.getDeliveryLongitude(),
                order.getNotes(),
                order.getCancelReason(),
                order.getCancelledBy(),
                order.getPlacedAt(),
                order.getAcceptedAt(),
                order.getReadyAt(),
                order.getPickedUpAt(),
                order.getDeliveredAt(),
                order.getCancelledAt(),
                order.getEstimatedDeliveryAt(),
                items,
                order.getUpdatedAt()
        );
    }
}
