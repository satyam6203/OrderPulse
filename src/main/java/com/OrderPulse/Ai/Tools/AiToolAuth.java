package com.OrderPulse.Ai.Tools;

import com.OrderPulse.Auth.DTO.AuthenticatedUser;
import com.OrderPulse.Order.Exception.OrderAccessDeniedException;
import com.OrderPulse.Order.Models.Order;
import com.OrderPulse.Order.Repository.OrderRepository;
import com.OrderPulse.User.Enums.Role;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

/**
 * Enforces JWT-derived authorization inside every Spring AI tool invocation
 * so prompt injection cannot trick the LLM into reading another user's order
 * or invoking admin operations.
 */
@Component
public class AiToolAuth {

    public static final String CTX_ACTOR = "actor";
    public static final String CTX_ORDER_ID = "authorizedOrderId";

    private final OrderRepository orderRepository;

    public AiToolAuth(OrderRepository orderRepository) {
        this.orderRepository = orderRepository;
    }

    public AuthenticatedUser requireActor(ToolContext context) {
        if (context == null || !(context.getContext().get(CTX_ACTOR) instanceof AuthenticatedUser actor)) {
            throw new OrderAccessDeniedException("Missing authenticated tool context");
        }
        return actor;
    }

    public void requireAdmin(ToolContext context) {
        AuthenticatedUser actor = requireActor(context);
        if (actor.role() != Role.ADMIN) {
            throw new OrderAccessDeniedException("ADMIN role is required for operations intelligence tools");
        }
    }

    public Optional<Order> loadAuthorizedOrder(String rawOrderId, ToolContext context) {
        AuthenticatedUser actor = requireActor(context);
        UUID orderId;
        try {
            orderId = UUID.fromString(rawOrderId.trim());
        } catch (IllegalArgumentException ex) {
            return Optional.empty();
        }

        Object scopedOrderId = context.getContext().get(CTX_ORDER_ID);
        if (scopedOrderId instanceof UUID allowedId && !allowedId.equals(orderId) && actor.role() != Role.ADMIN) {
            throw new OrderAccessDeniedException("You can only access the requested order");
        }

        Optional<Order> maybeOrder = orderRepository.findById(orderId);
        if (maybeOrder.isEmpty()) {
            return Optional.empty();
        }

        Order order = maybeOrder.get();
        boolean allowed = actor.role() == Role.ADMIN
                || order.getCustomer().getId().equals(actor.userId())
                || order.getRestaurant().getOwner().getId().equals(actor.userId())
                || (order.getRiderId() != null && order.getRiderId().equals(actor.userId()));

        if (!allowed) {
            throw new OrderAccessDeniedException("You do not have permission to access this order");
        }
        return Optional.of(order);
    }
}
