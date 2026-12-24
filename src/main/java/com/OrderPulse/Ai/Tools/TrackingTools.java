package com.OrderPulse.Ai.Tools;

import com.OrderPulse.Location.Models.RiderLocation;
import com.OrderPulse.Location.Service.LocationService;
import com.OrderPulse.Order.Models.Order;
import com.OrderPulse.Tracking.Service.EtaCalculator;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

@Component
@RequiredArgsConstructor
public class TrackingTools {

    private final AiToolAuth toolAuth;
    private final LocationService locationService;
    private final EtaCalculator etaCalculator;

    @Tool(name = "getRiderLocation", description = "Fetch the assigned rider's latest GPS location and online status for an authorized orderId. Returns unavailable if no rider is assigned or no ping exists.")
    public Map<String, Object> getRiderLocation(
            @ToolParam(description = "UUID of the order") String orderId,
            ToolContext toolContext
    ) {
        Optional<Order> maybeOrder = toolAuth.loadAuthorizedOrder(orderId, toolContext);
        if (maybeOrder.isEmpty()) {
            return Map.of("found", false, "orderId", orderId);
        }
        Order order = maybeOrder.get();
        if (order.getRiderId() == null) {
            return Map.of(
                    "found", true,
                    "riderAssigned", false,
                    "available", false,
                    "message", "No delivery rider has been assigned yet."
            );
        }

        RiderLocation loc = locationService.getLocation(order.getRiderId()).orElse(null);
        boolean online = locationService.isOnline(order.getRiderId(), Instant.now());

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("found", true);
        result.put("riderAssigned", true);
        result.put("riderId", order.getRiderId().toString());
        result.put("online", online);
        if (loc != null) {
            result.put("available", true);
            result.put("latitude", loc.latitude());
            result.put("longitude", loc.longitude());
            result.put("updatedAt", loc.updatedAt().toString());
        } else {
            result.put("available", false);
            result.put("message", "Rider location is currently unavailable.");
        }
        return result;
    }

    @Tool(name = "getOrderETA", description = "Compute the live estimated delivery time in minutes for an authorized orderId using real order and rider location data.")
    public Map<String, Object> getOrderETA(
            @ToolParam(description = "UUID of the order") String orderId,
            ToolContext toolContext
    ) {
        Optional<Order> maybeOrder = toolAuth.loadAuthorizedOrder(orderId, toolContext);
        if (maybeOrder.isEmpty()) {
            return Map.of("found", false, "orderId", orderId);
        }
        Order order = maybeOrder.get();
        if (order.getStatus().isTerminal()) {
            return Map.of(
                    "found", true,
                    "status", order.getStatus().name(),
                    "etaMinutes", 0,
                    "available", true
            );
        }

        RiderLocation loc = order.getRiderId() != null
                ? locationService.getLocation(order.getRiderId()).orElse(null)
                : null;
        int etaMinutes = etaCalculator.estimateMinutes(order, loc, Instant.now());

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("found", true);
        result.put("status", order.getStatus().name());
        result.put("etaMinutes", etaMinutes);
        result.put("riderLocationUsed", loc != null);
        result.put("available", true);
        return result;
    }
}
