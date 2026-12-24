package com.OrderPulse.Dispatch.DTO;

import java.util.List;

public record RiderOffersResponse(
        List<OfferSummary> offers
) {
}
