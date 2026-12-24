package com.OrderPulse.Ai.Tools;

import com.OrderPulse.Order.Enums.OrderStatus;
import com.OrderPulse.Order.Models.Order;
import com.OrderPulse.Restaurant.Models.Restaurant;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

@Component
@RequiredArgsConstructor
public class RestaurantTools {

    private final AiToolAuth toolAuth;

    @Tool(name = "getRestaurantStatus", description = "Fetch restaurant preparation status, expected prep time, and elapsed prep minutes for an authorized orderId.")
    public Map<String, Object> getRestaurantStatus(
            @ToolParam(description = "UUID of the order") String orderId,
            ToolContext toolContext
    ) {
        Optional<Order> maybeOrder = toolAuth.loadAuthorizedOrder(orderId, toolContext);
        if (maybeOrder.isEmpty()) {
            return Map.of("found", false, "orderId", orderId);
        }
        Order order = maybeOrder.get();
        Restaurant restaurant = order.getRestaurant();
        Instant now = Instant.now();

        Long prepMinutes = null;
        if (order.getAcceptedAt() != null) {
            Instant end = order.getReadyAt() != null ? order.getReadyAt() : now;
            prepMinutes = Math.max(0, Duration.between(order.getAcceptedAt(), end).toMinutes());
        }

        boolean foodPrepared = order.getStatus() == OrderStatus.READY
                || order.getStatus() == OrderStatus.PICKED_UP
                || order.getStatus() == OrderStatus.DELIVERED;

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("found", true);
        result.put("restaurantId", restaurant.getId().toString());
        result.put("restaurantName", restaurant.getName());
        result.put("restaurantStatus", restaurant.getStatus().name());
        result.put("expectedPrepTimeMinutes", restaurant.getAvgPrepTimeMinutes());
        result.put("actualPrepTimeMinutes", prepMinutes);
        result.put("foodPrepared", foodPrepared);
        return result;
    }
}
