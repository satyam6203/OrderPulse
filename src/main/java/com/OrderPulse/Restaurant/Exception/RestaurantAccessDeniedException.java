package com.OrderPulse.Restaurant.Exception;

public class RestaurantAccessDeniedException extends RuntimeException {

    public RestaurantAccessDeniedException(String message) {
        super(message);
    }
}
