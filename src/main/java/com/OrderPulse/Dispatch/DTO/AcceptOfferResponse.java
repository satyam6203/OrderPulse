package com.OrderPulse.Dispatch.DTO;

import com.OrderPulse.Dispatch.Enums.OfferStatus;

import java.time.Instant;
import java.util.UUID;

public record AcceptOfferResponse(
        UUID offerId,
        UUID orderId,
        UUID riderId,
        OfferStatus offerStatus,
        boolean batched,
        UUID batchedWithOrderId,
        Double surgeMultiplier,
        Instant respondedAt
) {
}
