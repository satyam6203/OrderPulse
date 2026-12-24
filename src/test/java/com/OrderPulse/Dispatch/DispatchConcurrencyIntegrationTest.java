package com.OrderPulse.Dispatch;

import com.OrderPulse.Auth.DTO.AuthenticatedUser;
import com.OrderPulse.Dispatch.Enums.OfferStatus;
import com.OrderPulse.Dispatch.Exception.OfferConflictException;
import com.OrderPulse.Dispatch.Models.DispatchOffer;
import com.OrderPulse.Dispatch.Repository.DispatchOfferRepository;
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

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
class DispatchConcurrencyIntegrationTest {

    @Autowired
    private DispatchService dispatchService;
    @Autowired
    private DispatchOfferRepository offerRepository;
    @Autowired
    private OrderRepository orderRepository;
    @Autowired
    private RiderRepository riderRepository;
    @Autowired
    private RestaurantRepository restaurantRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private LocationService locationService;

    @Test
    void parallelAcceptsNeverDoubleAssignOrder() throws Exception {
        int competingRiders = 10;
        User customer = createUser(Role.CUSTOMER);
        Restaurant restaurant = createRestaurant(createUser(Role.RESTAURANT));
        Order order = createReadyOrder(customer, restaurant);

        List<Rider> riders = new ArrayList<>();
        List<DispatchOffer> offers = new ArrayList<>();
        Instant now = Instant.now();

        for (int i = 0; i < competingRiders; i++) {
            Rider r = createRider(2, 12.9716, 77.5946, now);
            riders.add(r);
            offers.add(offerRepository.save(DispatchOffer.builder()
                    .orderId(order.getId())
                    .riderId(r.getId())
                    .status(OfferStatus.PENDING)
                    .distanceKm(0.5)
                    .offeredAt(now)
                    .expiresAt(now.plusSeconds(30))
                    .build()));
        }

        CountDownLatch ready = new CountDownLatch(competingRiders);
        CountDownLatch go = new CountDownLatch(1);
        AtomicInteger wins = new AtomicInteger();
        AtomicInteger conflicts = new AtomicInteger();

        try (ExecutorService pool = Executors.newFixedThreadPool(competingRiders)) {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < competingRiders; i++) {
                final Rider rider = riders.get(i);
                final DispatchOffer offer = offers.get(i);
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    try {
                        go.await();
                        AuthenticatedUser actor = new AuthenticatedUser(
                                rider.getId(), Role.RIDER, "j-" + rider.getId(), Instant.now().plusSeconds(300));
                        dispatchService.acceptOffer(actor, rider.getId(), offer.getId());
                        wins.incrementAndGet();
                    } catch (OfferConflictException ex) {
                        conflicts.incrementAndGet();
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                    }
                }));
            }
            ready.await();
            go.countDown();
            for (Future<?> f : futures) {
                f.get();
            }
        }

        assertEquals(1, wins.get(), "Exactly one rider must win the order");
        assertEquals(competingRiders - 1, conflicts.get(), "All other riders must receive conflict");

        Order reloaded = orderRepository.findById(order.getId()).orElseThrow();
        assertNotNull(reloaded.getRiderId());
        long acceptedCount = offerRepository.findByOrderId(order.getId()).stream()
                .filter(o -> o.getStatus() == OfferStatus.ACCEPTED)
                .count();
        assertEquals(1, acceptedCount);
    }

    @Test
    void parallelAcceptsNeverExceedRiderCapacity() throws Exception {
        User customer = createUser(Role.CUSTOMER);
        Restaurant restaurant = createRestaurant(createUser(Role.RESTAURANT));
        Order order1 = createReadyOrder(customer, restaurant);
        Order order2 = createReadyOrder(customer, restaurant);
        Instant now = Instant.now();

        Rider rider = createRider(1, 12.9716, 77.5946, now);
        DispatchOffer offer1 = offerRepository.save(DispatchOffer.builder()
                .orderId(order1.getId()).riderId(rider.getId())
                .status(OfferStatus.PENDING).offeredAt(now).expiresAt(now.plusSeconds(30)).build());
        DispatchOffer offer2 = offerRepository.save(DispatchOffer.builder()
                .orderId(order2.getId()).riderId(rider.getId())
                .status(OfferStatus.PENDING).offeredAt(now).expiresAt(now.plusSeconds(30)).build());

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        AtomicInteger wins = new AtomicInteger();
        AtomicInteger conflicts = new AtomicInteger();
        AuthenticatedUser actor = new AuthenticatedUser(rider.getId(), Role.RIDER, "j-cap", now.plusSeconds(300));

        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            List<Future<?>> futures = List.of(
                    pool.submit(() -> {
                        ready.countDown();
                        try {
                            go.await();
                            dispatchService.acceptOffer(actor, rider.getId(), offer1.getId());
                            wins.incrementAndGet();
                        } catch (OfferConflictException ex) {
                            conflicts.incrementAndGet();
                        } catch (InterruptedException ex) {
                            Thread.currentThread().interrupt();
                        }
                    }),
                    pool.submit(() -> {
                        ready.countDown();
                        try {
                            go.await();
                            dispatchService.acceptOffer(actor, rider.getId(), offer2.getId());
                            wins.incrementAndGet();
                        } catch (OfferConflictException ex) {
                            conflicts.incrementAndGet();
                        } catch (InterruptedException ex) {
                            Thread.currentThread().interrupt();
                        }
                    })
            );
            ready.await();
            go.countDown();
            for (Future<?> f : futures) {
                f.get();
            }
        }

        assertEquals(1, wins.get());
        assertEquals(1, conflicts.get());
        Rider reloaded = riderRepository.findById(rider.getId()).orElseThrow();
        assertEquals(1, reloaded.getActiveOrderCount());
    }

    @Test
    void acceptAfterTimeoutIsRejectedAndMarksOfferExpired() {
        User customer = createUser(Role.CUSTOMER);
        Restaurant restaurant = createRestaurant(createUser(Role.RESTAURANT));
        Order order = createReadyOrder(customer, restaurant);
        Instant past = Instant.now().minusSeconds(45);
        Rider rider = createRider(2, 12.9716, 77.5946, Instant.now());

        DispatchOffer expiredOffer = offerRepository.save(DispatchOffer.builder()
                .orderId(order.getId()).riderId(rider.getId())
                .status(OfferStatus.PENDING).offeredAt(past).expiresAt(past.plusSeconds(30)).build());

        AuthenticatedUser actor = new AuthenticatedUser(rider.getId(), Role.RIDER, "j-exp", Instant.now().plusSeconds(300));
        OfferConflictException ex = assertThrows(OfferConflictException.class,
                () -> dispatchService.acceptOffer(actor, rider.getId(), expiredOffer.getId()));

        assertEquals("OFFER_EXPIRED", ex.getCode());
        assertEquals(OfferStatus.EXPIRED, offerRepository.findById(expiredOffer.getId()).orElseThrow().getStatus());
        assertNull(orderRepository.findById(order.getId()).orElseThrow().getRiderId());
    }

    @Test
    void silentRiderGoesOfflineAfterSixtySeconds() {
        Instant stale = Instant.now().minusSeconds(90);
        Rider staleRider = createRider(2, 12.9716, 77.5946, stale);
        locationService.indexLocation(staleRider.getId(), 12.9716, 77.5946, stale);

        locationService.sweepOfflineRiders();

        Rider reloaded = riderRepository.findById(staleRider.getId()).orElseThrow();
        assertEquals(RiderStatus.OFFLINE, reloaded.getStatus());
        assertTrue(locationService.findNearestRiders(12.9716, 77.5946, 5.0, 10, null)
                .stream().noneMatch(r -> r.riderId().equals(staleRider.getId())));
    }

    private User createUser(Role role) {
        String id = UUID.randomUUID().toString();
        return userRepository.save(User.builder()
                .fullName(role.name() + " " + id.substring(0, 6))
                .email(role.name().toLowerCase() + "-" + id + "@test.local")
                .passwordHash("hashed")
                .role(role)
                .status(UserStatus.ACTIVE)
                .build());
    }

    private Restaurant createRestaurant(User owner) {
        return restaurantRepository.save(Restaurant.builder()
                .owner(owner).name("Race Kitchen").addressLine1("1 Main")
                .city("City").latitude(12.9716).longitude(77.5946)
                .status(RestaurantStatus.OPEN).avgPrepTimeMinutes(15).build());
    }

    private Order createReadyOrder(User customer, Restaurant restaurant) {
        return orderRepository.save(Order.builder()
                .customer(customer).restaurant(restaurant)
                .idempotencyKey("race-" + UUID.randomUUID())
                .status(OrderStatus.READY).paymentStatus(OrderPaymentStatus.SUCCEEDED)
                .subtotal(new BigDecimal("200.00")).deliveryFee(BigDecimal.ZERO).total(new BigDecimal("200.00"))
                .deliveryAddress("Addr").deliveryLatitude(12.98).deliveryLongitude(77.60)
                .placedAt(Instant.now()).readyAt(Instant.now()).build());
    }

    private Rider createRider(int capacity, double lat, double lng, Instant pingAt) {
        User u = createUser(Role.RIDER);
        return riderRepository.save(Rider.builder()
                .id(u.getId()).capacity(capacity).activeOrderCount(0)
                .status(RiderStatus.ONLINE).latitude(lat).longitude(lng).lastLocationAt(pingAt).build());
    }
}
