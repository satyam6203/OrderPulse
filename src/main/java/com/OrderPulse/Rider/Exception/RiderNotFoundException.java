package com.OrderPulse.Rider.Exception;

import java.util.UUID;

public class RiderNotFoundException extends RuntimeException {

    public RiderNotFoundException(UUID riderId) {
        super("Rider not found with id: " + riderId);
    }
}
