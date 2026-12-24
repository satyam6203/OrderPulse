package com.OrderPulse.Ai.Tools;

import com.OrderPulse.Order.Models.Order;
import com.OrderPulse.Order.Models.OrderStatusHistory;
import com.OrderPulse.Order.Repository.OrderStatusHistoryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Component
@RequiredArgsConstructor
public class OrderTools {

    private final AiToolAuth toolAuth;
    private final OrderStatusHistoryRepository historyRepository;

    @Tool(name = "getOrderDetails", description = "Fetch live verified order details, status, total, timestamps, and status history for an authorized orderId.")
    public Map<String, Object> getOrderDetails(
            @ToolParam(description = "UUID of the order to look up") String orderId,
            ToolContext toolContext
    ) {
        Optional<Order> maybeOrder = toolAuth.loadAuthorizedOrder(orderId, toolContext);
        if (maybeOrder.isEmpty()) {
            return Map.of("found", false, "orderId", orderId, "message", "Order not found");
        }
        Order order = maybeOrder.get();
        List<OrderStatusHistory> history = historyRepository.findByOrderIdOrderByChangedAtAsc(order.getId());

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("found", true);
        result.put("orderId", order.getId().toString());
        result.put("status", order.getStatus().name());
        result.put("paymentStatus", order.getPaymentStatus().name());
        result.put("total", order.getTotal());
        result.put("restaurantName", order.getRestaurant().getName());
        result.put("riderAssigned", order.getRiderId() != null);
        result.put("placedAt", order.getPlacedAt() != null ? order.getPlacedAt().toString() : null);
        result.put("acceptedAt", order.getAcceptedAt() != null ? order.getAcceptedAt().toString() : null);
        result.put("readyAt", order.getReadyAt() != null ? order.getReadyAt().toString() : null);
        result.put("pickedUpAt", order.getPickedUpAt() != null ? order.getPickedUpAt().toString() : null);
        result.put("deliveredAt", order.getDeliveredAt() != null ? order.getDeliveredAt().toString() : null);
        result.put("cancelReason", order.getCancelReason());
        result.put("historyCount", history.size());
        return result;
    }
}
