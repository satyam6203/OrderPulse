package com.OrderPulse.Ai.Tools;

import com.OrderPulse.Order.Models.Order;
import com.OrderPulse.Payment.Repository.PaymentEventRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

@Component
@RequiredArgsConstructor
public class PaymentTools {

    private final AiToolAuth toolAuth;
    private final PaymentEventRepository paymentEventRepository;

    @Tool(name = "getPaymentStatus", description = "Fetch the verified payment status for an authorized orderId. Never assume payment succeeded unless paymentStatus is SUCCEEDED.")
    public Map<String, Object> getPaymentStatus(
            @ToolParam(description = "UUID of the order") String orderId,
            ToolContext toolContext
    ) {
        Optional<Order> maybeOrder = toolAuth.loadAuthorizedOrder(orderId, toolContext);
        if (maybeOrder.isEmpty()) {
            return Map.of("found", false, "orderId", orderId);
        }
        Order order = maybeOrder.get();
        boolean webhookRecorded = paymentEventRepository.existsByOrderId(order.getId());

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("found", true);
        result.put("orderId", order.getId().toString());
        result.put("paymentStatus", order.getPaymentStatus().name());
        result.put("orderTotal", order.getTotal());
        result.put("webhookEventRecorded", webhookRecorded);
        return result;
    }
}
