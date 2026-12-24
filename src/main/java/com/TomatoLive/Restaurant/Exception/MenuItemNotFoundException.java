package com.TomatoLive.Restaurant.Exception;

import java.util.UUID;

public class MenuItemNotFoundException extends RuntimeException {

    public MenuItemNotFoundException(UUID itemId, UUID restaurantId) {
        super("Menu item not found with id: " + itemId + " for restaurant: " + restaurantId);
    }
}
