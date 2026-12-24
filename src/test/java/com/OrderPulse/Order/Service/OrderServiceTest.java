package com.OrderPulse.Order.Service;

import com.OrderPulse.Auth.DTO.AuthenticatedUser;
import com.OrderPulse.Order.DTO.CreateOrderRequest;
import com.OrderPulse.Order.DTO.OrderItemRequest;
import com.OrderPulse.Order.Enums.OrderPaymentStatus;
import com.OrderPulse.Order.Enums.OrderStatus;
import com.OrderPulse.Order.Events.OrderReadyEvent;
import com.OrderPulse.Order.Exception.InvalidOrderRequestException;
import com.OrderPulse.Order.Exception.InvalidOrderTransitionException;
import com.OrderPulse.Order.Exception.OrderAccessDeniedException;
import com.OrderPulse.Order.Exception.PaymentRequiredException;
import com.OrderPulse.Order.Models.Order;
import com.OrderPulse.Order.Repository.OrderItemRepository;
import com.OrderPulse.Order.Repository.OrderRepository;
import com.OrderPulse.Order.Repository.OrderStatusHistoryRepository;
import com.OrderPulse.Restaurant.Enums.RestaurantStatus;
import com.OrderPulse.Restaurant.Models.MenuItem;
import com.OrderPulse.Restaurant.Models.Restaurant;
import com.OrderPulse.Restaurant.Service.RestaurantService;
import com.OrderPulse.User.Enums.Role;
import com.OrderPulse.User.Enums.UserStatus;
import com.OrderPulse.User.Models.User;
import com.OrderPulse.User.Repository.UserAddressRepository;
import com.OrderPulse.User.Service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    @Mock
    private OrderRepository orderRepository;
    @Mock
    private OrderItemRepository orderItemRepository;
    @Mock
    private OrderStatusHistoryRepository historyRepository;
    @Mock
    private UserService userService;
    @Mock
    private UserAddressRepository userAddressRepository;
    @Mock
    private RestaurantService restaurantService;
    @Mock
    private ApplicationEventPublisher eventPublisher;

    @InjectMocks
    private OrderService orderService;

    private User customer;
    private User owner;
    private Restaurant restaurant;
    private AuthenticatedUser customerActor;
    private AuthenticatedUser ownerActor;
    private AuthenticatedUser riderActor;

    @BeforeEach
    void setUp() {
        customer = User.builder()
                .id(UUID.randomUUID()).fullName("Alice").email("alice@example.com")
                .passwordHash("h").role(Role.CUSTOMER).status(UserStatus.ACTIVE).build();
        owner = User.builder()
                .id(UUID.randomUUID()).fullName("Chef").email("chef@example.com")
                .passwordHash("h").role(Role.RESTAURANT).status(UserStatus.ACTIVE).build();
        restaurant = Restaurant.builder()
                .id(UUID.randomUUID()).owner(owner).name("Kitchen")
                .addressLine1("1 St").city("City").latitude(12.97).longitude(77.59)
                .status(RestaurantStatus.OPEN).avgPrepTimeMinutes(20).build();

        customerActor = new AuthenticatedUser(customer.getId(), Role.CUSTOMER, "j1", Instant.now().plusSeconds(900));
        ownerActor = new AuthenticatedUser(owner.getId(), Role.RESTAURANT, "j2", Instant.now().plusSeconds(900));
        riderActor = new AuthenticatedUser(UUID.randomUUID(), Role.RIDER, "j3", Instant.now().plusSeconds(900));
    }

    @Test
    void createOrderCalculatesServerTotalAndAggregatesDuplicateItems() {
        UUID itemId = UUID.randomUUID();
        MenuItem item = MenuItem.builder()
                .id(itemId).restaurant(restaurant).name("Biryani")
                .price(new BigDecimal("250.50")).available(true).build();

        when(orderRepository.findByCustomerIdAndIdempotencyKey(customer.getId(), "key-1"))
                .thenReturn(Optional.empty());
        when(userService.getUserEntityById(customer.getId())).thenReturn(customer);
        when(restaurantService.getRestaurantEntity(restaurant.getId())).thenReturn(restaurant);
        when(restaurantService.getMenuItemsForOrder(eqRestaurant(), any())).thenReturn(List.of(item));
        when(orderRepository.saveAndFlush(any(Order.class))).thenAnswer(inv -> {
            Order o = inv.getArgument(0);
            o.setId(UUID.randomUUID());
            return o;
        });

        CreateOrderRequest request = new CreateOrderRequest(
                restaurant.getId(),
                List.of(new OrderItemRequest(itemId, 1), new OrderItemRequest(itemId, 2)),
                null, "12 Main St", 12.98, 77.60, "No onion"
        );

        OrderService.CreateOrderResult result = orderService.createOrder(customerActor, " key-1 ", request);

        assertFalse(result.replayed());
        assertEquals(OrderStatus.PLACED, result.order().status());
        assertEquals(new BigDecimal("751.50"), result.order().total());
        assertEquals(1, result.order().items().size());
        assertEquals(3, result.order().items().getFirst().quantity());
    }

    @Test
    void createOrderReplaysExistingOrderForSameIdempotencyKey() {
        Order existing = buildOrder(OrderStatus.PLACED, OrderPaymentStatus.PENDING, null);
        when(orderRepository.findByCustomerIdAndIdempotencyKey(customer.getId(), "dup-key"))
                .thenReturn(Optional.of(existing));
        when(orderItemRepository.findByOrderId(existing.getId())).thenReturn(List.of());

        CreateOrderRequest request = new CreateOrderRequest(
                restaurant.getId(),
                List.of(new OrderItemRequest(UUID.randomUUID(), 1)),
                null, "12 Main St", 12.98, 77.60, null
        );

        OrderService.CreateOrderResult result = orderService.createOrder(customerActor, "dup-key", request);

        assertTrue(result.replayed());
        assertEquals(existing.getId(), result.order().id());
    }

    @Test
    void acceptRequiresPaymentSucceeded() {
        Order unpaid = buildOrder(OrderStatus.PLACED, OrderPaymentStatus.PENDING, null);
        when(orderRepository.findById(unpaid.getId())).thenReturn(Optional.of(unpaid));

        assertThrows(PaymentRequiredException.class,
                () -> orderService.updateStatus(ownerActor, unpaid.getId(), OrderStatus.ACCEPTED, null));
    }

    @Test
    void illegalTransitionAndUnauthorizedRoleAreRejected() {
        Order placed = buildOrder(OrderStatus.PLACED, OrderPaymentStatus.SUCCEEDED, null);
        when(orderRepository.findById(placed.getId())).thenReturn(Optional.of(placed));

        assertThrows(InvalidOrderTransitionException.class,
                () -> orderService.updateStatus(ownerActor, placed.getId(), OrderStatus.DELIVERED, null));
        assertThrows(OrderAccessDeniedException.class,
                () -> orderService.updateStatus(customerActor, placed.getId(), OrderStatus.ACCEPTED, null));
    }

    @Test
    void markReadyPublishesOrderReadyEvent() {
        Order accepted = buildOrder(OrderStatus.ACCEPTED, OrderPaymentStatus.SUCCEEDED, null);
        when(orderRepository.findById(accepted.getId())).thenReturn(Optional.of(accepted));
        when(orderRepository.save(accepted)).thenReturn(accepted);
        when(orderItemRepository.findByOrderId(accepted.getId())).thenReturn(List.of());

        orderService.updateStatus(ownerActor, accepted.getId(), OrderStatus.READY, "Cooked");

        assertEquals(OrderStatus.READY, accepted.getStatus());
        verify(eventPublisher).publishEvent(any(OrderReadyEvent.class));
    }

    @Test
    void pickedUpRequiresAssignedRider() {
        Order readyNoRider = buildOrder(OrderStatus.READY, OrderPaymentStatus.SUCCEEDED, null);
        when(orderRepository.findById(readyNoRider.getId())).thenReturn(Optional.of(readyNoRider));
        assertThrows(OrderAccessDeniedException.class,
                () -> orderService.updateStatus(riderActor, readyNoRider.getId(), OrderStatus.PICKED_UP, null));

        AuthenticatedUser admin = new AuthenticatedUser(UUID.randomUUID(), Role.ADMIN, "ja", Instant.now().plusSeconds(900));
        assertThrows(InvalidOrderTransitionException.class,
                () -> orderService.updateStatus(admin, readyNoRider.getId(), OrderStatus.PICKED_UP, null));
    }

    @Test
    void markPaymentSucceededValidatesAmountAndIsIdempotent() {
        Order order = buildOrder(OrderStatus.PLACED, OrderPaymentStatus.PENDING, null);
        when(orderRepository.findById(order.getId())).thenReturn(Optional.of(order));
        when(orderRepository.save(order)).thenReturn(order);

        assertThrows(InvalidOrderRequestException.class,
                () -> orderService.markPaymentSucceeded(order.getId(), new BigDecimal("10.00")));

        orderService.markPaymentSucceeded(order.getId(), new BigDecimal("500.00"));
        assertEquals(OrderPaymentStatus.SUCCEEDED, order.getPaymentStatus());

        // Idempotent replay does not error even if called again
        orderService.markPaymentSucceeded(order.getId(), new BigDecimal("500.00"));
        assertEquals(OrderPaymentStatus.SUCCEEDED, order.getPaymentStatus());
    }

    private UUID eqRestaurant() {
        return org.mockito.ArgumentMatchers.eq(restaurant.getId());
    }

    private Order buildOrder(OrderStatus status, OrderPaymentStatus paymentStatus, UUID riderId) {
        return Order.builder()
                .id(UUID.randomUUID())
                .customer(customer)
                .restaurant(restaurant)
                .riderId(riderId)
                .idempotencyKey("idem-" + UUID.randomUUID())
                .status(status)
                .paymentStatus(paymentStatus)
                .subtotal(new BigDecimal("500.00"))
                .deliveryFee(BigDecimal.ZERO)
                .total(new BigDecimal("500.00"))
                .deliveryAddress("12 Main St")
                .deliveryLatitude(12.97)
                .deliveryLongitude(77.59)
                .placedAt(Instant.now())
                .build();
    }
}
