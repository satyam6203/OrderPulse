package com.TomatoLive.Restaurant.Controller;

import com.TomatoLive.Auth.DTO.AuthenticatedUser;
import com.TomatoLive.Restaurant.DTO.CreateRestaurantRequest;
import com.TomatoLive.Restaurant.DTO.MenuItemRequest;
import com.TomatoLive.Restaurant.DTO.MenuItemResponse;
import com.TomatoLive.Restaurant.DTO.RestaurantResponse;
import com.TomatoLive.Restaurant.DTO.UpdateMenuItemAvailabilityRequest;
import com.TomatoLive.Restaurant.DTO.UpdateRestaurantRequest;
import com.TomatoLive.Restaurant.DTO.UpdateRestaurantStatusRequest;
import com.TomatoLive.Restaurant.Enums.RestaurantStatus;
import com.TomatoLive.Restaurant.Service.RestaurantService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/restaurants")
@RequiredArgsConstructor
public class RestaurantController {

    private final RestaurantService restaurantService;

    @PostMapping
    public ResponseEntity<RestaurantResponse> createRestaurant(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @Valid @RequestBody CreateRestaurantRequest request
    ) {
        RestaurantResponse created = restaurantService.createRestaurant(actor, request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(created.id())
                .toUri();
        return ResponseEntity.created(location).body(created);
    }

    @GetMapping
    public ResponseEntity<Page<RestaurantResponse>> listRestaurants(
            @RequestParam(required = false) RestaurantStatus status,
            @RequestParam(required = false) String city,
            @PageableDefault(size = 20) Pageable pageable
    ) {
        return ResponseEntity.ok(restaurantService.listRestaurants(status, city, pageable));
    }

    @GetMapping("/mine")
    public ResponseEntity<List<RestaurantResponse>> listMyRestaurants(
            @AuthenticationPrincipal AuthenticatedUser actor
    ) {
        return ResponseEntity.ok(restaurantService.listMyRestaurants(actor.userId()));
    }

    @GetMapping("/{restaurantId}")
    public ResponseEntity<RestaurantResponse> getRestaurant(@PathVariable UUID restaurantId) {
        return ResponseEntity.ok(restaurantService.getRestaurant(restaurantId));
    }

    @PatchMapping("/{restaurantId}")
    public ResponseEntity<RestaurantResponse> updateRestaurant(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable UUID restaurantId,
            @Valid @RequestBody UpdateRestaurantRequest request
    ) {
        return ResponseEntity.ok(restaurantService.updateRestaurant(actor, restaurantId, request));
    }

    @PatchMapping("/{restaurantId}/status")
    public ResponseEntity<RestaurantResponse> updateStatus(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable UUID restaurantId,
            @Valid @RequestBody UpdateRestaurantStatusRequest request
    ) {
        return ResponseEntity.ok(restaurantService.updateStatus(actor, restaurantId, request.status()));
    }

    @PostMapping("/{restaurantId}/menu")
    public ResponseEntity<MenuItemResponse> addMenuItem(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable UUID restaurantId,
            @Valid @RequestBody MenuItemRequest request
    ) {
        MenuItemResponse created = restaurantService.addMenuItem(actor, restaurantId, request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{itemId}")
                .buildAndExpand(created.id())
                .toUri();
        return ResponseEntity.created(location).body(created);
    }

    @GetMapping("/{restaurantId}/menu")
    public ResponseEntity<List<MenuItemResponse>> listMenuItems(
            @PathVariable UUID restaurantId,
            @RequestParam(defaultValue = "false") boolean availableOnly
    ) {
        return ResponseEntity.ok(restaurantService.listMenuItems(restaurantId, availableOnly));
    }

    @GetMapping("/{restaurantId}/menu/{itemId}")
    public ResponseEntity<MenuItemResponse> getMenuItem(
            @PathVariable UUID restaurantId,
            @PathVariable UUID itemId
    ) {
        return ResponseEntity.ok(restaurantService.getMenuItem(restaurantId, itemId));
    }

    @PutMapping("/{restaurantId}/menu/{itemId}")
    public ResponseEntity<MenuItemResponse> updateMenuItem(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable UUID restaurantId,
            @PathVariable UUID itemId,
            @Valid @RequestBody MenuItemRequest request
    ) {
        return ResponseEntity.ok(restaurantService.updateMenuItem(actor, restaurantId, itemId, request));
    }

    @PatchMapping("/{restaurantId}/menu/{itemId}/availability")
    public ResponseEntity<MenuItemResponse> updateMenuItemAvailability(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable UUID restaurantId,
            @PathVariable UUID itemId,
            @Valid @RequestBody UpdateMenuItemAvailabilityRequest request
    ) {
        return ResponseEntity.ok(
                restaurantService.updateMenuItemAvailability(actor, restaurantId, itemId, request.available())
        );
    }

    @DeleteMapping("/{restaurantId}/menu/{itemId}")
    public ResponseEntity<Void> deleteMenuItem(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable UUID restaurantId,
            @PathVariable UUID itemId
    ) {
        restaurantService.deleteMenuItem(actor, restaurantId, itemId);
        return ResponseEntity.noContent().build();
    }
}
