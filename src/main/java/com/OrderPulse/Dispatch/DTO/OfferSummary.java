package com.OrderPulse.Dispatch.DTO;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.UUID;

public record OfferSummary(
        @JsonProperty("offer_id")
        UUID offerId,
        @JsonProperty("order_id")
        UUID orderId
) {
}
