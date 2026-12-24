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
import com.TomatoLive.User.Enums.UserStatus;
import com.TomatoLive.User.Models.User;
import com.TomatoLive.User.Service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RestaurantServiceTest {

    @Mock
    private RestaurantRepository restaurantRepository;
    @Mock
    private MenuItemRepository menuItemRepository;
    @Mock
    private UserService userService;

    @InjectMocks
    private RestaurantService restaurantService;

    private User owner;
    private AuthenticatedUser ownerActor;
    private AuthenticatedUser customerActor;
    private AuthenticatedUser adminActor;
    private Restaurant restaurant;

    @BeforeEach
    void setUp() {
        owner = User.builder()
                .id(UUID.randomUUID())
                .fullName("Chef Owner")
                .email("owner@example.com")
                .passwordHash("hashed")
                .role(Role.RESTAURANT)
                .status(UserStatus.ACTIVE)
                .build();

        ownerActor = new AuthenticatedUser(owner.getId(), Role.RESTAURANT, "jti-1", Instant.now().plusSeconds(900));
        customerActor = new AuthenticatedUser(UUID.randomUUID(), Role.CUSTOMER, "jti-2", Instant.now().plusSeconds(900));
        adminActor = new AuthenticatedUser(UUID.randomUUID(), Role.ADMIN, "jti-3", Instant.now().plusSeconds(900));

        restaurant = Restaurant.builder()
                .id(UUID.randomUUID())
                .owner(owner)
                .name("Spice Garden")
                .addressLine1("100 MG Road")
                .city("Bengaluru")
                .latitude(12.9716)
                .longitude(77.5946)
                .status(RestaurantStatus.OPEN)
                .avgPrepTimeMinutes(20)
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();
    }

    @Test
    void createRestaurantAllowsOwnerAndDefaultsPrepTime() {
        CreateRestaurantRequest request = new CreateRestaurantRequest(
                "  Spice Garden ", " Authentic food ", " North Indian ", " +919999999999 ",
                " 100 MG Road ", " ", " Bengaluru ", 12.9716, 77.5946, null
        );
        when(userService.getUserEntityById(owner.getId())).thenReturn(owner);
        when(restaurantRepository.save(any(Restaurant.class))).thenAnswer(inv -> {
            Restaurant r = inv.getArgument(0);
            r.setId(UUID.randomUUID());
            return r;
        });

        RestaurantResponse response = restaurantService.createRestaurant(ownerActor, request);

        assertEquals("Spice Garden", response.name());
        assertEquals(20, response.avgPrepTimeMinutes());
        assertEquals(RestaurantStatus.OPEN, response.status());
        assertEquals(owner.getId(), response.ownerId());
    }

    @Test
    void createRestaurantRejectsCustomerRole() {
        CreateRestaurantRequest request = new CreateRestaurantRequest(
                "Test", null, null, null, "123 St", null, "City", 12.0, 77.0, 15
        );

        assertThrows(RestaurantAccessDeniedException.class,
                () -> restaurantService.createRestaurant(customerActor, request));
        verify(restaurantRepository, never()).save(any());
    }

    @Test
    void updateRestaurantChecksOwnershipOrAdmin() {
        when(restaurantRepository.findById(restaurant.getId())).thenReturn(Optional.of(restaurant));
        when(restaurantRepository.save(restaurant)).thenReturn(restaurant);

        AuthenticatedUser otherOwner = new AuthenticatedUser(UUID.randomUUID(), Role.RESTAURANT, "jti-x", Instant.now().plusSeconds(900));
        assertThrows(RestaurantAccessDeniedException.class,
                () -> restaurantService.updateRestaurant(otherOwner, restaurant.getId(),
                        new UpdateRestaurantRequest("Hacked", null, null, null, null, null, null, null, null, null)));

        RestaurantResponse updatedByAdmin = restaurantService.updateRestaurant(
                adminActor, restaurant.getId(),
                new UpdateRestaurantRequest("  Spice Garden Plus ", null, null, null, null, null, null, null, null, 25)
        );
        assertEquals("Spice Garden Plus", updatedByAdmin.name());
        assertEquals(25, updatedByAdmin.avgPrepTimeMinutes());

        assertThrows(InvalidRestaurantRequestException.class,
                () -> restaurantService.updateRestaurant(ownerActor, restaurant.getId(),
                        new UpdateRestaurantRequest("   ", null, null, null, null, null, null, null, null, null)));
    }

    @Test
    void listRestaurantsFiltersByStatusAndCity() {
        Pageable pageable = PageRequest.of(0, 10);
        Page<Restaurant> page = new PageImpl<>(List.of(restaurant), pageable, 1);

        when(restaurantRepository.findByStatusAndCityIgnoreCase(RestaurantStatus.OPEN, "Bengaluru", pageable)).thenReturn(page);
        when(restaurantRepository.findByStatus(RestaurantStatus.OPEN, pageable)).thenReturn(page);
        when(restaurantRepository.findByCityIgnoreCase("Bengaluru", pageable)).thenReturn(page);
        when(restaurantRepository.findAll(pageable)).thenReturn(page);

        assertEquals(1, restaurantService.listRestaurants(RestaurantStatus.OPEN, " Bengaluru ", pageable).getTotalElements());
        assertEquals(1, restaurantService.listRestaurants(RestaurantStatus.OPEN, null, pageable).getTotalElements());
        assertEquals(1, restaurantService.listRestaurants(null, "Bengaluru", pageable).getTotalElements());
        assertEquals(1, restaurantService.listRestaurants(null, "  ", pageable).getTotalElements());
    }

    @Test
    void addMenuItemScalesPriceToTwoDecimals() {
        when(restaurantRepository.findById(restaurant.getId())).thenReturn(Optional.of(restaurant));
        when(menuItemRepository.save(any(MenuItem.class))).thenAnswer(inv -> {
            MenuItem m = inv.getArgument(0);
            m.setId(UUID.randomUUID());
            return m;
        });

        MenuItemRequest request = new MenuItemRequest(
                " Paneer Tikka ", " Smoky ", " Starters ", new BigDecimal("249.5"), null, true, 15
        );
        MenuItemResponse response = restaurantService.addMenuItem(ownerActor, restaurant.getId(), request);

        assertEquals("Paneer Tikka", response.name());
        assertEquals(new BigDecimal("249.50"), response.price());
        assertTrue(response.available());
        assertTrue(response.veg());
    }

    @Test
    void updateMenuItemAvailabilityAndDelete() {
        MenuItem item = MenuItem.builder()
                .id(UUID.randomUUID())
                .restaurant(restaurant)
                .name("Biryani")
                .price(new BigDecimal("320.00"))
                .available(true)
                .build();

        when(restaurantRepository.findById(restaurant.getId())).thenReturn(Optional.of(restaurant));
        when(menuItemRepository.findByIdAndRestaurantId(item.getId(), restaurant.getId())).thenReturn(Optional.of(item));
        when(menuItemRepository.save(item)).thenReturn(item);

        MenuItemResponse unavailable = restaurantService.updateMenuItemAvailability(
                ownerActor, restaurant.getId(), item.getId(), false
        );
        assertFalse(unavailable.available());

        restaurantService.deleteMenuItem(ownerActor, restaurant.getId(), item.getId());
        verify(menuItemRepository).delete(item);
    }

    @Test
    void menuLookupThrowsWhenRestaurantOrItemMissing() {
        UUID missingRestaurant = UUID.randomUUID();
        UUID missingItem = UUID.randomUUID();

        when(restaurantRepository.existsById(missingRestaurant)).thenReturn(false);
        assertThrows(RestaurantNotFoundException.class,
                () -> restaurantService.getMenuItem(missingRestaurant, missingItem));

        when(restaurantRepository.existsById(restaurant.getId())).thenReturn(true);
        when(menuItemRepository.findByIdAndRestaurantId(missingItem, restaurant.getId())).thenReturn(Optional.empty());
        assertThrows(MenuItemNotFoundException.class,
                () -> restaurantService.getMenuItem(restaurant.getId(), missingItem));
    }
}
