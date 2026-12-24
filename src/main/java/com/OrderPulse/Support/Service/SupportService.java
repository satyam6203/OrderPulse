package com.OrderPulse.Support.Service;

import com.OrderPulse.Auth.DTO.AuthenticatedUser;
import com.OrderPulse.Location.Models.RiderLocation;
import com.OrderPulse.Location.Service.LocationService;
import com.OrderPulse.Order.Enums.OrderPaymentStatus;
import com.OrderPulse.Order.Enums.OrderStatus;
import com.OrderPulse.Order.Exception.OrderAccessDeniedException;
import com.OrderPulse.Order.Models.Order;
import com.OrderPulse.Order.Models.OrderStatusHistory;
import com.OrderPulse.Order.Repository.OrderRepository;
import com.OrderPulse.Order.Repository.OrderStatusHistoryRepository;
import com.OrderPulse.Support.DTO.SupportAskRequest;
import com.OrderPulse.Support.DTO.SupportAskResponse;
import com.OrderPulse.Tracking.Service.EtaCalculator;
import com.OrderPulse.User.Enums.Role;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Grounded AI support service: answers order questions exclusively through
 * deterministic tool calls over live database/location state so it never
 * invents an order status or ETA.
 */
@Service
@RequiredArgsConstructor
public class SupportService {

    private final OrderRepository orderRepository;
    private final OrderStatusHistoryRepository historyRepository;
    private final LocationService locationService;
    private final EtaCalculator etaCalculator;

    @Transactional(readOnly = true)
    public SupportAskResponse ask(AuthenticatedUser actor, SupportAskRequest request) {
        List<SupportAskResponse.ToolCallRecord> toolCalls = new ArrayList<>();
        Instant now = Instant.now();

        // Tool 1: lookup_order
        Optional<Order> maybeOrder = orderRepository.findById(request.orderId());
        if (maybeOrder.isEmpty()) {
            toolCalls.add(new SupportAskResponse.ToolCallRecord(
                    "lookup_order",
                    Map.of("order_id", request.orderId().toString(), "found", false)
            ));
            return new SupportAskResponse(
                    request.orderId(),
                    null,
                    "ORDER_NOT_FOUND",
                    null,
                    "I could not find an order with id " + request.orderId() + ".",
                    true,
                    toolCalls
            );
        }

        Order order = maybeOrder.get();
        ensureAuthorized(actor, order);

        Map<String, Object> orderToolResult = new LinkedHashMap<>();
        orderToolResult.put("order_id", order.getId().toString());
        orderToolResult.put("found", true);
        orderToolResult.put("status", order.getStatus().name());
        orderToolResult.put("payment_status", order.getPaymentStatus().name());
        orderToolResult.put("restaurant", order.getRestaurant().getName());
        orderToolResult.put("total", order.getTotal());
        orderToolResult.put("rider_assigned", order.getRiderId() != null);
        toolCalls.add(new SupportAskResponse.ToolCallRecord("lookup_order", orderToolResult));

        // Tool 2: get_rider_location (only if rider assigned)
        RiderLocation riderLocation = null;
        if (order.getRiderId() != null) {
            riderLocation = locationService.getLocation(order.getRiderId()).orElse(null);
            Map<String, Object> locResult = new LinkedHashMap<>();
            locResult.put("rider_id", order.getRiderId().toString());
            if (riderLocation != null) {
                locResult.put("latitude", riderLocation.latitude());
                locResult.put("longitude", riderLocation.longitude());
                locResult.put("updated_at", riderLocation.updatedAt().toString());
                locResult.put("online", locationService.isOnline(order.getRiderId(), now));
            } else {
                locResult.put("online", false);
            }
            toolCalls.add(new SupportAskResponse.ToolCallRecord("get_rider_location", locResult));
        }

        // Tool 3: get_order_history
        List<OrderStatusHistory> history = historyRepository.findByOrderIdOrderByChangedAtAsc(order.getId());
        toolCalls.add(new SupportAskResponse.ToolCallRecord(
                "get_order_history",
                Map.of(
                        "event_count", history.size(),
                        "latest_status", history.isEmpty() ? order.getStatus().name()
                                : history.getLast().getToStatus().name()
                )
        ));

        // Tool 4: estimate_eta & classify_delay
        int etaMinutes = etaCalculator.estimateMinutes(order, riderLocation, now);
        toolCalls.add(new SupportAskResponse.ToolCallRecord(
                "estimate_eta",
                Map.of("eta_minutes", etaMinutes)
        ));

        String delayReason = classifyDelayReason(order, riderLocation, now);
        toolCalls.add(new SupportAskResponse.ToolCallRecord(
                "classify_delay",
                Map.of("delay_reason", delayReason)
        ));

        String answer = composeGroundedAnswer(request.question(), order, riderLocation, etaMinutes, delayReason);
        return new SupportAskResponse(
                order.getId(),
                order.getStatus().name(),
                delayReason,
                etaMinutes,
                answer,
                true,
                toolCalls
        );
    }

    public String classifyDelayReason(Order order, RiderLocation riderLocation, Instant now) {
        OrderStatus status = order.getStatus();
        if (status == OrderStatus.CANCELLED) {
            return "CANCELLED";
        }
        if (status == OrderStatus.DELIVERED) {
            return "NONE";
        }
        if (status == OrderStatus.PLACED && order.getPaymentStatus() != OrderPaymentStatus.SUCCEEDED) {
            return "AWAITING_PAYMENT";
        }
        if (status == OrderStatus.ACCEPTED && order.getAcceptedAt() != null) {
            int prep = order.getRestaurant().getAvgPrepTimeMinutes() != null
                    ? order.getRestaurant().getAvgPrepTimeMinutes() : 20;
            if (Duration.between(order.getAcceptedAt(), now).toMinutes() > prep) {
                return "RESTAURANT_PREP_DELAY";
            }
        }
        if (status == OrderStatus.READY && order.getRiderId() == null) {
            return "WAITING_FOR_RIDER_DISPATCH";
        }
        if (status == OrderStatus.READY && riderLocation == null) {
            return "RIDER_OFFLINE";
        }
        if (status == OrderStatus.PICKED_UP && order.getEstimatedDeliveryAt() != null
                && now.isAfter(order.getEstimatedDeliveryAt())) {
            return "RIDER_TRANSIT_DELAY";
        }
        if (order.getEstimatedDeliveryAt() != null && now.isAfter(order.getEstimatedDeliveryAt())) {
            return status == OrderStatus.READY ? "PICKUP_DELAY" : "RESTAURANT_PREP_DELAY";
        }
        return "ON_TIME";
    }

    private String composeGroundedAnswer(
            String question,
            Order order,
            RiderLocation riderLocation,
            int etaMinutes,
            String delayReason
    ) {
        String lower = question.toLowerCase(Locale.ROOT);
        boolean askingWhyLate = lower.contains("late") || lower.contains("delay") || lower.contains("slow") || lower.contains("why");

        String base = "Order " + order.getId() + " from " + order.getRestaurant().getName()
                + " is currently " + order.getStatus().name() + ".";

        if (order.getStatus() == OrderStatus.DELIVERED) {
            return base + " It has been delivered.";
        }
        if (order.getStatus() == OrderStatus.CANCELLED) {
            String reason = order.getCancelReason() != null ? " Reason: " + order.getCancelReason() + "." : "";
            return base + " This order was cancelled." + reason;
        }

        String riderDetail = order.getRiderId() == null
                ? " No rider is assigned yet."
                : riderLocation != null
                        ? String.format(Locale.ROOT, " Rider is assigned (last seen at %.5f, %.5f).",
                                riderLocation.latitude(), riderLocation.longitude())
                        : " Rider is assigned, waiting for a fresh location ping.";

        String etaDetail = " Estimated ETA: " + etaMinutes + " minute" + (etaMinutes == 1 ? "" : "s") + ".";

        String delayDetail = switch (delayReason) {
            case "AWAITING_PAYMENT" -> " Payment has not succeeded yet, so the restaurant cannot accept the order.";
            case "RESTAURANT_PREP_DELAY" -> " Delay reason: RESTAURANT_PREP_DELAY (preparation exceeded the average prep time).";
            case "WAITING_FOR_RIDER_DISPATCH" -> " Delay reason: WAITING_FOR_RIDER_DISPATCH (food is ready and waiting for an available rider).";
            case "RIDER_OFFLINE" -> " Delay reason: RIDER_OFFLINE (no recent rider location ping).";
            case "RIDER_TRANSIT_DELAY" -> " Delay reason: RIDER_TRANSIT_DELAY (delivery is past the initial ETA).";
            case "PICKUP_DELAY" -> " Delay reason: PICKUP_DELAY (rider is still en route to pick up the ready order).";
            default -> askingWhyLate ? " The order is currently ON_TIME with no recorded delay." : "";
        };

        return base + riderDetail + etaDetail + delayDetail;
    }

    private void ensureAuthorized(AuthenticatedUser actor, Order order) {
        UUID userId = actor.userId();
        boolean allowed = actor.role() == Role.ADMIN
                || order.getCustomer().getId().equals(userId)
                || order.getRestaurant().getOwner().getId().equals(userId)
                || (order.getRiderId() != null && order.getRiderId().equals(userId));
        if (!allowed) {
            throw new OrderAccessDeniedException("You do not have permission to query support for this order");
        }
    }
}
