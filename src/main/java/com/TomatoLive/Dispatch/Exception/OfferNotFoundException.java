package com.TomatoLive.Dispatch.Exception;

import java.util.UUID;

public class OfferNotFoundException extends RuntimeException {

    public OfferNotFoundException(UUID offerId) {
        super("Dispatch offer not found with id: " + offerId);
    }
}
