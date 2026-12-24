package com.TomatoLive.Dispatch.DTO;

import com.TomatoLive.Dispatch.Enums.OfferStatus;

import java.time.Instant;
import java.util.UUID;

public record AcceptOfferResponse(
        UUID offerId,
        UUID orderId,
        UUID riderId,
        OfferStatus offerStatus,
        Instant respondedAt
) {
}
