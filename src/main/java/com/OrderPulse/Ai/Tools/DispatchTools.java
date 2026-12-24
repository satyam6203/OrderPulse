package com.OrderPulse.Ai.Tools;

import com.OrderPulse.Dispatch.Enums.OfferStatus;
import com.OrderPulse.Dispatch.Models.DispatchOffer;
import com.OrderPulse.Dispatch.Repository.DispatchOfferRepository;
import com.OrderPulse.Order.Models.Order;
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
public class DispatchTools {

    private final AiToolAuth toolAuth;
    private final DispatchOfferRepository offerRepository;

    @Tool(name = "getDispatchStatus", description = "Fetch rider assignment and dispatch offer status (pending, expired, accepted attempts) for an authorized orderId.")
    public Map<String, Object> getDispatchStatus(
            @ToolParam(description = "UUID of the order") String orderId,
            ToolContext toolContext
    ) {
        Optional<Order> maybeOrder = toolAuth.loadAuthorizedOrder(orderId, toolContext);
        if (maybeOrder.isEmpty()) {
            return Map.of("found", false, "orderId", orderId);
        }
        Order order = maybeOrder.get();
        List<DispatchOffer> offers = offerRepository.findByOrderId(order.getId());

        long pendingCount = offers.stream().filter(o -> o.getStatus() == OfferStatus.PENDING).count();
        long expiredCount = offers.stream().filter(o -> o.getStatus() == OfferStatus.EXPIRED).count();
        long rejectedCount = offers.stream().filter(o -> o.getStatus() == OfferStatus.REJECTED).count();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("found", true);
        result.put("orderId", order.getId().toString());
        result.put("orderStatus", order.getStatus().name());
        result.put("riderAssigned", order.getRiderId() != null);
        result.put("riderId", order.getRiderId() != null ? order.getRiderId().toString() : null);
        result.put("totalOffersSent", offers.size());
        result.put("pendingOffers", pendingCount);
        result.put("expiredOffers", expiredCount);
        result.put("rejectedOffers", rejectedCount);
        return result;
    }
}
