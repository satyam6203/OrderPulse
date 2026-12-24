package com.OrderPulse.Eval;

import com.OrderPulse.Auth.Service.AuthService;
import com.OrderPulse.Location.Service.LocationService;
import com.OrderPulse.Restaurant.Enums.RestaurantStatus;
import com.OrderPulse.Restaurant.Models.MenuItem;
import com.OrderPulse.Restaurant.Models.Restaurant;
import com.OrderPulse.Restaurant.Repository.MenuItemRepository;
import com.OrderPulse.Restaurant.Repository.RestaurantRepository;
import com.OrderPulse.Rider.Enums.RiderStatus;
import com.OrderPulse.Rider.Models.Rider;
import com.OrderPulse.Rider.Repository.RiderRepository;
import com.OrderPulse.User.Enums.Role;
import com.OrderPulse.User.Models.User;
import com.OrderPulse.User.Service.UserService;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/eval")
@RequiredArgsConstructor
public class EvalController {

    private final UserService userService;
    private final AuthService authService;
    private final RiderRepository riderRepository;
    private final RestaurantRepository restaurantRepository;
    private final MenuItemRepository menuItemRepository;
    private final LocationService locationService;

    @Value("${app.eval.enabled:false}")
    private boolean evalEnabled;

    @PostMapping("/actors")
    @Transactional
    public ResponseEntity<?> createActors(
            @RequestBody EvalActorsRequest request,
            HttpServletRequest httpRequest
    ) {
        if (!evalEnabled) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of(
                    "code", "EVAL_DISABLED",
                    "message", "Eval endpoint is disabled (set EVAL_ENABLED=true to enable)"
            ));
        }

        double baseLat = request.near() != null ? request.near().lat() : 12.9716;
        double baseLng = request.near() != null ? request.near().lng() : 77.5946;
        int riderCapacity = request.riderCapacity() != null && request.riderCapacity() > 0
                ? request.riderCapacity() : 2;
        int riderCount = request.riders() != null ? Math.max(0, request.riders()) : 0;
        int restaurantCount = request.restaurants() != null ? Math.max(0, request.restaurants()) : 0;
        int customerCount = request.customers() != null ? Math.max(0, request.customers()) : 0;

        String batch = UUID.randomUUID().toString().substring(0, 8);
        Instant now = Instant.now();

        List<EvalRider> riders = new ArrayList<>(riderCount);
        for (int i = 0; i < riderCount; i++) {
            double lat = baseLat + (i % 10) * 0.001;
            double lng = baseLng + (i / 10) * 0.001;
            User user = userService.createUserEntity(
                    "Eval Rider " + i,
                    "eval-rider-" + batch + "-" + i + "@tomato.local",
                    null,
                    "EvalPass!" + batch,
                    Role.RIDER,
                    true
            );
            Rider rider = Rider.builder()
                    .id(user.getId())
                    .capacity(riderCapacity)
                    .activeOrderCount(0)
                    .status(RiderStatus.ONLINE)
                    .latitude(lat)
                    .longitude(lng)
                    .lastLocationAt(now)
                    .vehicleType("BIKE")
                    .evalActor(true)
                    .build();
            riderRepository.save(rider);
            locationService.indexLocation(user.getId(), lat, lng, now);

            String token = authService.issueEvalToken(user);
            riders.add(new EvalRider(user.getId(), token, riderCapacity));
        }

        List<EvalActor> restaurants = new ArrayList<>(restaurantCount);
        for (int i = 0; i < restaurantCount; i++) {
            double lat = baseLat + (i % 5) * 0.002;
            double lng = baseLng + (i / 5) * 0.002;
            User owner = userService.createUserEntity(
                    "Eval Restaurant " + i,
                    "eval-restaurant-" + batch + "-" + i + "@tomato.local",
                    null,
                    "EvalPass!" + batch,
                    Role.RESTAURANT,
                    true
            );
            Restaurant restaurant = Restaurant.builder()
                    .owner(owner)
                    .name("Eval Kitchen " + i)
                    .addressLine1("Eval Street " + i)
                    .city("TomatoCity")
                    .latitude(lat)
                    .longitude(lng)
                    .status(RestaurantStatus.OPEN)
                    .avgPrepTimeMinutes(15)
                    .evalActor(true)
                    .build();
            Restaurant saved = restaurantRepository.save(restaurant);
            menuItemRepository.save(MenuItem.builder()
                    .restaurant(saved)
                    .name("Eval Combo")
                    .category("Mains")
                    .price(new BigDecimal("199.00"))
                    .available(true)
                    .veg(true)
                    .build());

            String token = authService.issueEvalToken(owner);
            restaurants.add(new EvalActor(saved.getId(), token));
        }

        List<EvalActor> customers = new ArrayList<>(customerCount);
        for (int i = 0; i < customerCount; i++) {
            User customer = userService.createUserEntity(
                    "Eval Customer " + i,
                    "eval-customer-" + batch + "-" + i + "@tomato.local",
                    null,
                    "EvalPass!" + batch,
                    Role.CUSTOMER,
                    true
            );
            String token = authService.issueEvalToken(customer);
            customers.add(new EvalActor(customer.getId(), token));
        }

        return ResponseEntity.ok(new EvalActorsResponse(riders, restaurants, customers));
    }

    public record Near(double lat, double lng) {
    }

    public record EvalActorsRequest(
            Integer riders,
            Integer restaurants,
            Integer customers,
            Near near,
            @JsonProperty("rider_capacity")
            Integer riderCapacity
    ) {
    }

    public record EvalRider(UUID id, String token, int capacity) {
    }

    public record EvalActor(UUID id, String token) {
    }

    public record EvalActorsResponse(
            List<EvalRider> riders,
            List<EvalActor> restaurants,
            List<EvalActor> customers
    ) {
    }
}
