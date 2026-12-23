package com.OrderPulse.User.Exception;

import java.util.UUID;

public class UserAddressNotFoundException extends RuntimeException {

    public UserAddressNotFoundException(UUID addressId, UUID userId) {
        super("Address not found with id: " + addressId + " for user: " + userId);
    }
}
