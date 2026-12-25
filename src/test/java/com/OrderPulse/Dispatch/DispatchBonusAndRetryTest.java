package com.OrderPulse.Dispatch;

import com.OrderPulse.Common.RateLimitFilter;
import com.OrderPulse.Dispatch.DTO.SurgeStatusResponse;
import com.OrderPulse.Dispatch.Models.DispatchOffer;
import com.OrderPulse.Dispatch.Service.DispatchService;
import com.OrderPulse.Location.Service.LocationService;
import com.OrderPulse.Order.Enums.OrderPaymentStatus;
import com.OrderPulse.Order.Enums.OrderStatus;
import com.OrderPulse.Order.Models.Order;
import com.OrderPulse.Order.Repository.OrderRepository;
import com.OrderPulse.Restaurant.Enums.RestaurantStatus;
import com.OrderPulse.Restaurant.Models.Restaurant;
import com.OrderPulse.Restaurant.Repository.RestaurantRepository;
import com.OrderPulse.Rider.Enums.RiderStatus;
import com.OrderPulse.Rider.Models.Rider;
import com.OrderPulse.Rider.Repository.RiderRepository;
import com.OrderPulse.User.Enums.Role;
import com.OrderPulse.User.Enums.UserStatus;
import com.OrderPulse.User.Models.User;
import com.OrderPulse.User.Repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
class DispatchBonusAndRetryTest {

    @Autowired
    private DispatchService dispatchService;
    @Autowired
    private LocationService locationService;
    @Autowired
    private OrderRepository orderRepository;
    @Autowired
    private RiderRepository riderRepository;
    @Autowired
    private RestaurantRepository restaurantRepository;
    @Autowired
    private UserRepository userRepository;

    @Test
    void batchesSecondOrderOnSameRouteToRiderWithCapacity() {
        User customer = saveUser(Role.CUSTOMER);
        Restaurant restaurant = saveRestaurant(saveUser(Role.RESTAURANT), 12.9716, 77.5946);
        User riderUser = saveUser(Role.RIDER);
        Instant now = Instant.now();

        // Rider already carries 1 active order with capacity 2
        Rider rider = riderRepository.save(Rider.builder()
                .id(riderUser.getId())
                .capacity(2)
                .activeOrderCount(1)
                .status(RiderStatus.ONLINE)
                .latitude(12.9720)
                .longitude(77.5950)
                .lastLocationAt(now)
                .build());
        locationService.indexLocation(rider.getId(), 12.9720, 77.5950, now);

        Order existingOrder = saveReadyOrder(customer, restaurant, rider.getId(), 12.9780, 77.6000);
        // Second order nearby restaurant and nearby dropoff -> compatible batch!
        Order secondOrder = saveReadyOrder(customer, restaurant, null, 12.9790, 77.6010);

        Optional<DispatchOffer> offered = dispatchService.dispatchOrder(secondOrder.getId());
        assertTrue(offered.isPresent());
        assertEquals(rider.getId(), offered.get().getRiderId());
        assertTrue(offered.get().isBatched());
        assertEquals(existingOrder.getId(), offered.get().getBatchedWithOrderId());
    }

    @Test
    void surgeCalculationExpandsRadiusUnderHighDemand() {
        User customer = saveUser(Role.CUSTOMER);
        Restaurant restaurant = saveRestaurant(saveUser(Role.RESTAURANT), 12.9716, 77.5946);
        // Ensure several unassigned READY orders exist
        for (int i = 0; i < 6; i++) {
            saveReadyOrder(customer, restaurant, null, 12.98, 77.60);
        }

        SurgeStatusResponse surge = dispatchService.computeSurgeStatus();
        assertTrue(surge.waitingReadyOrders() >= 6);
        assertTrue(surge.surgeMultiplier() >= 1.0);
        assertTrue(surge.effectiveInitialRadiusKm() >= 5.0);
    }

    @Test
    void retrySweepReEnqueuesUnassignedReadyOrders() {
        User customer = saveUser(Role.CUSTOMER);
        Restaurant restaurant = saveRestaurant(saveUser(Role.RESTAURANT), 12.9716, 77.5946);
        Order orphan = saveReadyOrder(customer, restaurant, null, 12.98, 77.60);

        int enqueued = dispatchService.retryUnassignedReadyOrders();
        assertTrue(enqueued >= 1);
        assertTrue(orderRepository.findById(orphan.getId()).isPresent());
    }

    @Test
    void rateLimiterReturns429WhenLimitExceeded() throws Exception {
        RateLimitFilter filter = new RateLimitFilter(new ObjectMapper(), true, 2, 1);

        MockHttpServletRequest req1 = new MockHttpServletRequest("POST", "/api/support/ask");
        req1.setRemoteAddr("10.0.0.99");
        MockHttpServletResponse res1 = new MockHttpServletResponse();
        filter.doFilter(req1, res1, new MockFilterChain());
        assertEquals(200, res1.getStatus());

        MockHttpServletRequest req2 = new MockHttpServletRequest("POST", "/api/support/ask");
        req2.setRemoteAddr("10.0.0.99");
        MockHttpServletResponse res2 = new MockHttpServletResponse();
        filter.doFilter(req2, res2, new MockFilterChain());
        assertEquals(429, res2.getStatus());
        assertTrue(res2.getContentAsString().contains("RATE_LIMITED"));
    }

    private User saveUser(Role role) {
        String id = UUID.randomUUID().toString();
        return userRepository.save(User.builder()
                .fullName(role.name() + " " + id.substring(0, 5))
                .email(role.name().toLowerCase() + "-" + id + "@bonus.local")
                .passwordHash("hashed")
                .role(role)
                .status(UserStatus.ACTIVE)
                .build());
    }

    private Restaurant saveRestaurant(User owner, double lat, double lng) {
        return restaurantRepository.save(Restaurant.builder()
                .owner(owner).name("Batch Kitchen").addressLine1("1 St")
                .city("City").latitude(lat).longitude(lng)
                .status(RestaurantStatus.OPEN).avgPrepTimeMinutes(15).build());
    }

    private Order saveReadyOrder(User customer, Restaurant restaurant, UUID riderId, double dropLat, double dropLng) {
        return orderRepository.save(Order.builder()
                .customer(customer).restaurant(restaurant).riderId(riderId)
                .idempotencyKey("b-" + UUID.randomUUID())
                .status(OrderStatus.READY).paymentStatus(OrderPaymentStatus.SUCCEEDED)
                .subtotal(new BigDecimal("180.00")).deliveryFee(BigDecimal.ZERO).total(new BigDecimal("180.00"))
                .deliveryAddress("Drop").deliveryLatitude(dropLat).deliveryLongitude(dropLng)
                .placedAt(Instant.now()).readyAt(Instant.now()).build());
    }
}
