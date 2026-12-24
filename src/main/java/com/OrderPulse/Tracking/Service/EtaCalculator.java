package com.OrderPulse.Tracking.Service;

import com.OrderPulse.Common.GeoUtils;
import com.OrderPulse.Location.Models.RiderLocation;
import com.OrderPulse.Order.Enums.OrderStatus;
import com.OrderPulse.Order.Models.Order;
import com.OrderPulse.Restaurant.Models.Restaurant;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

@Component
public class EtaCalculator {

    private static final double AVERAGE_CITY_SPEED_KMH = 25.0;
    private static final int PICKUP_BUFFER_MINUTES = 2;

    public int estimateMinutes(Order order, RiderLocation riderLocation, Instant now) {
        OrderStatus status = order.getStatus();
        if (status == OrderStatus.DELIVERED || status == OrderStatus.CANCELLED) {
            return 0;
        }

        Restaurant restaurant = order.getRestaurant();
        double deliveryDistanceKm = GeoUtils.haversineKm(
                restaurant.getLatitude(), restaurant.getLongitude(),
                order.getDeliveryLatitude(), order.getDeliveryLongitude()
        );

        if (status == OrderStatus.PICKED_UP && riderLocation != null) {
            double toCustomerKm = GeoUtils.haversineKm(
                    riderLocation.latitude(), riderLocation.longitude(),
                    order.getDeliveryLatitude(), order.getDeliveryLongitude()
            );
            return travelMinutes(toCustomerKm);
        }

        if (status == OrderStatus.READY) {
            double toRestaurantKm = riderLocation != null
                    ? GeoUtils.haversineKm(
                            riderLocation.latitude(), riderLocation.longitude(),
                            restaurant.getLatitude(), restaurant.getLongitude())
                    : 1.5;
            return travelMinutes(toRestaurantKm) + PICKUP_BUFFER_MINUTES + travelMinutes(deliveryDistanceKm);
        }

        int prepMinutes = restaurant.getAvgPrepTimeMinutes() != null ? restaurant.getAvgPrepTimeMinutes() : 20;
        int elapsedMinutes = 0;
        if (order.getAcceptedAt() != null) {
            elapsedMinutes = (int) Math.max(0, Duration.between(order.getAcceptedAt(), now).toMinutes());
        }
        int remainingPrep = Math.max(2, prepMinutes - elapsedMinutes);
        return remainingPrep + travelMinutes(deliveryDistanceKm);
    }

    private int travelMinutes(double distanceKm) {
        double raw = (distanceKm / AVERAGE_CITY_SPEED_KMH) * 60.0;
        return Math.max(1, (int) Math.ceil(raw));
    }
}
