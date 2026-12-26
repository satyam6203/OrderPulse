package com.OrderPulse.Eval;

import com.OrderPulse.Auth.Service.AuthService;
import com.OrderPulse.Common.Config.AppProperties;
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
import com.OrderPulse.User.Enums.UserStatus;
import com.OrderPulse.User.Models.User;
import com.OrderPulse.User.Repository.UserRepository;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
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

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthService authService;
    private final RiderRepository riderRepository;
    private final RestaurantRepository restaurantRepository;
    private final MenuItemRepository menuItemRepository;
    private final LocationService locationService;
    private final AppProperties appProperties;

    @PostMapping("/actors")
    @Transactional
    public ResponseEntity<?> createActors(
            @RequestBody EvalActorsRequest request,
            HttpServletRequest httpRequest
    ) {
        if (!appProperties.getEval().isEnabled()) {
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
        // Hash once per batch instead of N times so seeding 100+ actors stays fast
        String batchPasswordHash = passwordEncoder.encode("EvalPass!" + batch);
        Instant now = Instant.now();

        List<User> allUsers = new ArrayList<>(riderCount + restaurantCount + customerCount);
        for (int i = 0; i < riderCount; i++) {
            allUsers.add(buildEvalUser("Eval Rider " + i, "eval-rider-" + batch + "-" + i + "@tomato.local", batchPasswordHash, Role.RIDER));
        }
        for (int i = 0; i < restaurantCount; i++) {
            allUsers.add(buildEvalUser("Eval Restaurant " + i, "eval-restaurant-" + batch + "-" + i + "@tomato.local", batchPasswordHash, Role.RESTAURANT));
        }
        for (int i = 0; i < customerCount; i++) {
            allUsers.add(buildEvalUser("Eval Customer " + i, "eval-customer-" + batch + "-" + i + "@tomato.local", batchPasswordHash, Role.CUSTOMER));
        }

        // Batch-save all users without redundant existsByEmail queries (UUID-tagged emails are unique)
        List<User> savedUsers = userRepository.saveAll(allUsers);
        List<User> riderUsers = savedUsers.subList(0, riderCount);
        List<User> restaurantOwners = savedUsers.subList(riderCount, riderCount + restaurantCount);
        List<User> customerUsers = savedUsers.subList(riderCount + restaurantCount, savedUsers.size());

        List<Rider> riderEntities = new ArrayList<>(riderCount);
        List<EvalRider> riders = new ArrayList<>(riderCount);
        for (int i = 0; i < riderCount; i++) {
            User user = riderUsers.get(i);
            double lat = baseLat + (i % 10) * 0.001;
            double lng = baseLng + (i / 10) * 0.001;
            riderEntities.add(Rider.builder()
                    .id(user.getId())
                    .capacity(riderCapacity)
                    .activeOrderCount(0)
                    .status(RiderStatus.ONLINE)
                    .latitude(lat)
                    .longitude(lng)
                    .lastLocationAt(now)
                    .vehicleType("BIKE")
                    .evalActor(true)
                    .build());
            locationService.indexLocation(user.getId(), lat, lng, now);
            riders.add(new EvalRider(user.getId(), authService.issueEvalAccessTokenFast(user), riderCapacity));
        }
        if (!riderEntities.isEmpty()) {
            riderRepository.saveAll(riderEntities);
        }

        List<Restaurant> restaurantEntities = new ArrayList<>(restaurantCount);
        for (int i = 0; i < restaurantCount; i++) {
            double lat = baseLat + (i % 5) * 0.002;
            double lng = baseLng + (i / 5) * 0.002;
            restaurantEntities.add(Restaurant.builder()
                    .owner(restaurantOwners.get(i))
                    .name("Eval Kitchen " + i)
                    .addressLine1("Eval Street " + i)
                    .city("TomatoCity")
                    .latitude(lat)
                    .longitude(lng)
                    .status(RestaurantStatus.OPEN)
                    .avgPrepTimeMinutes(15)
                    .evalActor(true)
                    .build());
        }
        List<Restaurant> savedRestaurants = restaurantEntities.isEmpty()
                ? List.of()
                : restaurantRepository.saveAll(restaurantEntities);

        List<MenuItem> menuItems = new ArrayList<>(savedRestaurants.size());
        List<EvalActor> restaurants = new ArrayList<>(savedRestaurants.size());
        for (int i = 0; i < savedRestaurants.size(); i++) {
            Restaurant saved = savedRestaurants.get(i);
            menuItems.add(MenuItem.builder()
                    .restaurant(saved)
                    .name("Eval Combo")
                    .category("Mains")
                    .price(new BigDecimal("199.00"))
                    .available(true)
                    .veg(true)
                    .build());
            restaurants.add(new EvalActor(saved.getId(), authService.issueEvalAccessTokenFast(restaurantOwners.get(i))));
        }
        if (!menuItems.isEmpty()) {
            menuItemRepository.saveAll(menuItems);
        }

        List<EvalActor> customers = new ArrayList<>(customerCount);
        for (User customer : customerUsers) {
            customers.add(new EvalActor(customer.getId(), authService.issueEvalAccessTokenFast(customer)));
        }

        return ResponseEntity.ok(new EvalActorsResponse(riders, restaurants, customers));
    }

    private User buildEvalUser(String fullName, String email, String passwordHash, Role role) {
        return User.builder()
                .fullName(fullName)
                .email(email)
                .passwordHash(passwordHash)
                .role(role)
                .status(UserStatus.ACTIVE)
                .emailVerified(true)
                .evalActor(true)
                .build();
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
