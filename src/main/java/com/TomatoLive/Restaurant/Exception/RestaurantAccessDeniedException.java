package com.TomatoLive.Restaurant.Exception;

public class RestaurantAccessDeniedException extends RuntimeException {

    public RestaurantAccessDeniedException(String message) {
        super(message);
    }
}
