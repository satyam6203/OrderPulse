package com.TomatoLive.Restaurant.Service;

import com.TomatoLive.Auth.DTO.AuthenticatedUser;
import com.TomatoLive.Restaurant.DTO.CreateRestaurantRequest;
import com.TomatoLive.Restaurant.DTO.MenuItemRequest;
import com.TomatoLive.Restaurant.DTO.MenuItemResponse;
import com.TomatoLive.Restaurant.DTO.RestaurantResponse;
import com.TomatoLive.Restaurant.DTO.UpdateRestaurantRequest;
import com.TomatoLive.Restaurant.Enums.RestaurantStatus;
import com.TomatoLive.Restaurant.Exception.InvalidRestaurantRequestException;
import com.TomatoLive.Restaurant.Exception.MenuItemNotFoundException;
import com.TomatoLive.Restaurant.Exception.RestaurantAccessDeniedException;
import com.TomatoLive.Restaurant.Exception.RestaurantNotFoundException;
import com.TomatoLive.Restaurant.Models.MenuItem;
import com.TomatoLive.Restaurant.Models.Restaurant;
import com.TomatoLive.Restaurant.Repository.MenuItemRepository;
import com.TomatoLive.Restaurant.Repository.RestaurantRepository;
import com.TomatoLive.User.Enums.Role;
import com.TomatoLive.User.Models.User;
import com.TomatoLive.User.Service.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.RoundingMode;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class RestaurantService {

    private final RestaurantRepository restaurantRepository;
    private final MenuItemRepository menuItemRepository;
    private final UserService userService;

    @Transactional
    public RestaurantResponse createRestaurant(AuthenticatedUser actor, CreateRestaurantRequest request) {
        if (actor.role() != Role.RESTAURANT && actor.role() != Role.ADMIN) {
            throw new RestaurantAccessDeniedException("Only RESTAURANT or ADMIN users can create restaurants");
        }

        User owner = userService.getUserEntityById(actor.userId());
        Restaurant restaurant = Restaurant.builder()
                .owner(owner)
                .name(trimRequired(request.name(), "Restaurant name"))
                .description(trimToNull(request.description()))
                .cuisineType(trimToNull(request.cuisineType()))
                .phone(trimToNull(request.phone()))
                .addressLine1(trimRequired(request.addressLine1(), "Address line 1"))
                .addressLine2(trimToNull(request.addressLine2()))
                .city(trimRequired(request.city(), "City"))
                .latitude(request.latitude())
                .longitude(request.longitude())
                .status(RestaurantStatus.OPEN)
                .avgPrepTimeMinutes(request.avgPrepTimeMinutes() != null ? request.avgPrepTimeMinutes() : 20)
                .evalActor(false)
                .build();

        return RestaurantResponse.from(restaurantRepository.save(restaurant));
    }

    @Transactional
    public Restaurant createEvalRestaurant(User owner, String name, String city, Double latitude, Double longitude) {
        Restaurant restaurant = Restaurant.builder()
                .owner(owner)
                .name(name)
                .addressLine1("Eval location")
                .city(city)
                .latitude(latitude)
                .longitude(longitude)
                .status(RestaurantStatus.OPEN)
                .avgPrepTimeMinutes(15)
                .evalActor(true)
                .build();
        return restaurantRepository.save(restaurant);
    }

    @Transactional(readOnly = true)
    public RestaurantResponse getRestaurant(UUID restaurantId) {
        return RestaurantResponse.from(getRestaurantEntity(restaurantId));
    }

    @Transactional(readOnly = true)
    public Restaurant getRestaurantEntity(UUID restaurantId) {
        return restaurantRepository.findById(restaurantId)
                .orElseThrow(() -> new RestaurantNotFoundException(restaurantId));
    }

    @Transactional(readOnly = true)
    public Page<RestaurantResponse> listRestaurants(RestaurantStatus status, String city, Pageable pageable) {
        String normalizedCity = trimToNull(city);
        Page<Restaurant> page;

        if (status != null && normalizedCity != null) {
            page = restaurantRepository.findByStatusAndCityIgnoreCase(status, normalizedCity, pageable);
        } else if (status != null) {
            page = restaurantRepository.findByStatus(status, pageable);
        } else if (normalizedCity != null) {
            page = restaurantRepository.findByCityIgnoreCase(normalizedCity, pageable);
        } else {
            page = restaurantRepository.findAll(pageable);
        }

        return page.map(RestaurantResponse::from);
    }

    @Transactional(readOnly = true)
    public List<RestaurantResponse> listMyRestaurants(UUID ownerId) {
        return restaurantRepository.findByOwnerId(ownerId)
                .stream()
                .map(RestaurantResponse::from)
                .toList();
    }

    @Transactional
    public RestaurantResponse updateRestaurant(
            AuthenticatedUser actor,
            UUID restaurantId,
            UpdateRestaurantRequest request
    ) {
        Restaurant restaurant = getOwnedRestaurantOrAdmin(actor, restaurantId);

        if (request.name() != null) {
            restaurant.setName(trimRequired(request.name(), "Restaurant name"));
        }
        if (request.description() != null) {
            restaurant.setDescription(trimToNull(request.description()));
        }
        if (request.cuisineType() != null) {
            restaurant.setCuisineType(trimToNull(request.cuisineType()));
        }
        if (request.phone() != null) {
            restaurant.setPhone(trimToNull(request.phone()));
        }
        if (request.addressLine1() != null) {
            restaurant.setAddressLine1(trimRequired(request.addressLine1(), "Address line 1"));
        }
        if (request.addressLine2() != null) {
            restaurant.setAddressLine2(trimToNull(request.addressLine2()));
        }
        if (request.city() != null) {
            restaurant.setCity(trimRequired(request.city(), "City"));
        }
        if (request.latitude() != null) {
            restaurant.setLatitude(request.latitude());
        }
        if (request.longitude() != null) {
            restaurant.setLongitude(request.longitude());
        }
        if (request.avgPrepTimeMinutes() != null) {
            restaurant.setAvgPrepTimeMinutes(request.avgPrepTimeMinutes());
        }

        return RestaurantResponse.from(restaurantRepository.save(restaurant));
    }

    @Transactional
    public RestaurantResponse updateStatus(AuthenticatedUser actor, UUID restaurantId, RestaurantStatus status) {
        if (status == null) {
            throw new InvalidRestaurantRequestException("Status is required");
        }
        Restaurant restaurant = getOwnedRestaurantOrAdmin(actor, restaurantId);
        restaurant.setStatus(status);
        return RestaurantResponse.from(restaurantRepository.save(restaurant));
    }

    @Transactional
    public MenuItemResponse addMenuItem(AuthenticatedUser actor, UUID restaurantId, MenuItemRequest request) {
        Restaurant restaurant = getOwnedRestaurantOrAdmin(actor, restaurantId);

        MenuItem item = MenuItem.builder()
                .restaurant(restaurant)
                .name(trimRequired(request.name(), "Item name"))
                .description(trimToNull(request.description()))
                .category(trimToNull(request.category()))
                .price(request.price().setScale(2, RoundingMode.HALF_UP))
                .available(request.available() == null || request.available())
                .veg(Boolean.TRUE.equals(request.veg()))
                .prepTimeMinutes(request.prepTimeMinutes())
                .build();

        return MenuItemResponse.from(menuItemRepository.save(item));
    }

    @Transactional(readOnly = true)
    public List<MenuItemResponse> listMenuItems(UUID restaurantId, boolean availableOnly) {
        ensureRestaurantExists(restaurantId);
        List<MenuItem> items = availableOnly
                ? menuItemRepository.findByRestaurantIdAndAvailableTrueOrderByCategoryAscNameAsc(restaurantId)
                : menuItemRepository.findByRestaurantIdOrderByCategoryAscNameAsc(restaurantId);
        return items.stream().map(MenuItemResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public MenuItemResponse getMenuItem(UUID restaurantId, UUID itemId) {
        ensureRestaurantExists(restaurantId);
        return MenuItemResponse.from(findMenuItemOrThrow(restaurantId, itemId));
    }

    @Transactional(readOnly = true)
    public List<MenuItem> getMenuItemsForOrder(UUID restaurantId, Collection<UUID> itemIds) {
        ensureRestaurantExists(restaurantId);
        return menuItemRepository.findByRestaurantIdAndIdIn(restaurantId, itemIds);
    }

    @Transactional
    public MenuItemResponse updateMenuItem(
            AuthenticatedUser actor,
            UUID restaurantId,
            UUID itemId,
            MenuItemRequest request
    ) {
        getOwnedRestaurantOrAdmin(actor, restaurantId);
        MenuItem item = findMenuItemOrThrow(restaurantId, itemId);

        item.setName(trimRequired(request.name(), "Item name"));
        item.setDescription(trimToNull(request.description()));
        item.setCategory(trimToNull(request.category()));
        item.setPrice(request.price().setScale(2, RoundingMode.HALF_UP));
        if (request.available() != null) {
            item.setAvailable(request.available());
        }
        if (request.veg() != null) {
            item.setVeg(request.veg());
        }
        item.setPrepTimeMinutes(request.prepTimeMinutes());

        return MenuItemResponse.from(menuItemRepository.save(item));
    }

    @Transactional
    public MenuItemResponse updateMenuItemAvailability(
            AuthenticatedUser actor,
            UUID restaurantId,
            UUID itemId,
            boolean available
    ) {
        getOwnedRestaurantOrAdmin(actor, restaurantId);
        MenuItem item = findMenuItemOrThrow(restaurantId, itemId);
        item.setAvailable(available);
        return MenuItemResponse.from(menuItemRepository.save(item));
    }

    @Transactional
    public void deleteMenuItem(AuthenticatedUser actor, UUID restaurantId, UUID itemId) {
        getOwnedRestaurantOrAdmin(actor, restaurantId);
        MenuItem item = findMenuItemOrThrow(restaurantId, itemId);
        menuItemRepository.delete(item);
    }

    @Transactional
    public long deleteEvalRestaurants() {
        return restaurantRepository.deleteByEvalActorTrue();
    }

    private Restaurant getOwnedRestaurantOrAdmin(AuthenticatedUser actor, UUID restaurantId) {
        Restaurant restaurant = getRestaurantEntity(restaurantId);
        boolean isOwner = restaurant.getOwner().getId().equals(actor.userId());
        if (!isOwner && actor.role() != Role.ADMIN) {
            throw new RestaurantAccessDeniedException("You do not have permission to modify this restaurant");
        }
        return restaurant;
    }

    private void ensureRestaurantExists(UUID restaurantId) {
        if (!restaurantRepository.existsById(restaurantId)) {
            throw new RestaurantNotFoundException(restaurantId);
        }
    }

    private MenuItem findMenuItemOrThrow(UUID restaurantId, UUID itemId) {
        return menuItemRepository.findByIdAndRestaurantId(itemId, restaurantId)
                .orElseThrow(() -> new MenuItemNotFoundException(itemId, restaurantId));
    }

    private String trimRequired(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new InvalidRestaurantRequestException(fieldName + " must not be blank");
        }
        return value.trim();
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
