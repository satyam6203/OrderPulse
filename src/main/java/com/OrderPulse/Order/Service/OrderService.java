package com.OrderPulse.Order.Service;

import com.OrderPulse.Auth.DTO.AuthenticatedUser;
import com.OrderPulse.Order.DTO.CreateOrderRequest;
import com.OrderPulse.Order.DTO.OrderItemRequest;
import com.OrderPulse.Order.DTO.OrderItemResponse;
import com.OrderPulse.Order.DTO.OrderResponse;
import com.OrderPulse.Order.DTO.OrderStatusHistoryResponse;
import com.OrderPulse.Order.Enums.OrderPaymentStatus;
import com.OrderPulse.Order.Enums.OrderStatus;
import com.OrderPulse.Order.Events.OrderReadyEvent;
import com.OrderPulse.Order.Events.OrderStatusChangedEvent;
import com.OrderPulse.Order.Exception.InvalidOrderRequestException;
import com.OrderPulse.Order.Exception.InvalidOrderTransitionException;
import com.OrderPulse.Order.Exception.OrderAccessDeniedException;
import com.OrderPulse.Order.Exception.OrderNotFoundException;
import com.OrderPulse.Order.Exception.PaymentRequiredException;
import com.OrderPulse.Order.Models.Order;
import com.OrderPulse.Order.Models.OrderItem;
import com.OrderPulse.Order.Models.OrderStatusHistory;
import com.OrderPulse.Order.Repository.OrderItemRepository;
import com.OrderPulse.Order.Repository.OrderRepository;
import com.OrderPulse.Order.Repository.OrderStatusHistoryRepository;
import com.OrderPulse.Restaurant.Models.MenuItem;
import com.OrderPulse.Restaurant.Models.Restaurant;
import com.OrderPulse.Restaurant.Service.RestaurantService;
import com.OrderPulse.User.Enums.Role;
import com.OrderPulse.User.Exception.UserAddressNotFoundException;
import com.OrderPulse.User.Models.User;
import com.OrderPulse.User.Models.UserAddress;
import com.OrderPulse.User.Repository.UserAddressRepository;
import com.OrderPulse.User.Service.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class OrderService {

    private static final long DEFAULT_DELIVERY_TRAVEL_MINUTES = 15L;
    private static final Set<OrderStatus> ACTIVE_RIDER_STATUSES = EnumSet.of(
            OrderStatus.READY,
            OrderStatus.PICKED_UP
    );

    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final OrderStatusHistoryRepository historyRepository;
    private final UserService userService;
    private final UserAddressRepository userAddressRepository;
    private final RestaurantService restaurantService;
    private final ApplicationEventPublisher eventPublisher;

    @Transactional
    public CreateOrderResult createOrder(
            AuthenticatedUser actor,
            String rawIdempotencyKey,
            CreateOrderRequest request
    ) {
        if (actor.role() != Role.CUSTOMER && actor.role() != Role.ADMIN) {
            throw new OrderAccessDeniedException("Only CUSTOMER or ADMIN users can place orders");
        }

        String idempotencyKey = normalizeIdempotencyKey(rawIdempotencyKey);

        Optional<Order> existing = orderRepository.findByCustomerIdAndIdempotencyKey(actor.userId(), idempotencyKey);
        if (existing.isPresent()) {
            return new CreateOrderResult(toResponse(existing.get()), true);
        }

        User customer = userService.getUserEntityById(actor.userId());
        Restaurant restaurant = restaurantService.getRestaurantEntity(request.restaurantId());
        if (!restaurant.isAcceptingOrders()) {
            throw new InvalidOrderRequestException("Restaurant is currently not accepting orders");
        }

        DeliveryLocation delivery = resolveDeliveryLocation(actor.userId(), request);
        List<OrderItemSpec> itemSpecs = buildItemSpecs(restaurant.getId(), request.items());

        BigDecimal subtotal = itemSpecs.stream()
                .map(OrderItemSpec::lineTotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal deliveryFee = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        BigDecimal total = subtotal.add(deliveryFee).setScale(2, RoundingMode.HALF_UP);

        Instant now = Instant.now();
        long etaMinutes = restaurant.getAvgPrepTimeMinutes() + DEFAULT_DELIVERY_TRAVEL_MINUTES;

        Order order = Order.builder()
                .customer(customer)
                .restaurant(restaurant)
                .idempotencyKey(idempotencyKey)
                .status(OrderStatus.PLACED)
                .paymentStatus(OrderPaymentStatus.PENDING)
                .subtotal(subtotal)
                .deliveryFee(deliveryFee)
                .total(total)
                .deliveryAddress(delivery.address())
                .deliveryLatitude(delivery.latitude())
                .deliveryLongitude(delivery.longitude())
                .notes(trimToNull(request.notes()))
                .placedAt(now)
                .estimatedDeliveryAt(now.plus(etaMinutes, ChronoUnit.MINUTES))
                .build();

        Order savedOrder = orderRepository.saveAndFlush(order);

        List<OrderItem> savedItems = new ArrayList<>(itemSpecs.size());
        for (OrderItemSpec spec : itemSpecs) {
            savedItems.add(OrderItem.builder()
                    .order(savedOrder)
                    .menuItemId(spec.menuItem().getId())
                    .itemName(spec.menuItem().getName())
                    .unitPrice(spec.unitPrice())
                    .quantity(spec.quantity())
                    .lineTotal(spec.lineTotal())
                    .build());
        }
        orderItemRepository.saveAll(savedItems);

        recordHistory(savedOrder, null, OrderStatus.PLACED, actor.userId(), actor.role(), "Order placed", now);
        eventPublisher.publishEvent(new OrderStatusChangedEvent(
                savedOrder.getId(), null, OrderStatus.PLACED, null, now
        ));

        List<OrderItemResponse> itemResponses = savedItems.stream().map(OrderItemResponse::from).toList();
        return new CreateOrderResult(OrderResponse.from(savedOrder, itemResponses), false);
    }

    @Transactional(readOnly = true)
    public Optional<OrderResponse> findExistingByIdempotencyKey(UUID customerId, String rawIdempotencyKey) {
        String key = normalizeIdempotencyKey(rawIdempotencyKey);
        return orderRepository.findByCustomerIdAndIdempotencyKey(customerId, key).map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public OrderResponse getOrder(AuthenticatedUser actor, UUID orderId) {
        Order order = getOrderEntity(orderId);
        ensureCanView(actor, order);
        return toResponse(order);
    }

    @Transactional(readOnly = true)
    public Order getOrderEntity(UUID orderId) {
        return orderRepository.findById(orderId)
                .orElseThrow(() -> new OrderNotFoundException(orderId));
    }

    @Transactional(readOnly = true)
    public Page<OrderResponse> listOrders(AuthenticatedUser actor, OrderStatus status, Pageable pageable) {
        Page<Order> page = switch (actor.role()) {
            case CUSTOMER -> status != null
                    ? orderRepository.findByCustomerIdAndStatus(actor.userId(), status, pageable)
                    : orderRepository.findByCustomerId(actor.userId(), pageable);
            case RESTAURANT -> status != null
                    ? orderRepository.findByRestaurantOwnerIdAndStatus(actor.userId(), status, pageable)
                    : orderRepository.findByRestaurantOwnerId(actor.userId(), pageable);
            case RIDER -> status != null
                    ? orderRepository.findByRiderIdAndStatus(actor.userId(), status, pageable)
                    : orderRepository.findByRiderId(actor.userId(), pageable);
            case ADMIN -> status != null
                    ? orderRepository.findByStatus(status, pageable)
                    : orderRepository.findAll(pageable);
        };
        return page.map(this::toResponse);
    }

    @Transactional
    public OrderResponse updateStatus(
            AuthenticatedUser actor,
            UUID orderId,
            OrderStatus targetStatus,
            String reason
    ) {
        Order order = getOrderEntity(orderId);
        OrderStatus currentStatus = order.getStatus();

        if (!currentStatus.canTransitionTo(targetStatus)) {
            throw new InvalidOrderTransitionException(currentStatus, targetStatus);
        }

        ensureCanTransition(actor, order, currentStatus, targetStatus);

        if (targetStatus == OrderStatus.ACCEPTED && order.getPaymentStatus() != OrderPaymentStatus.SUCCEEDED) {
            throw new PaymentRequiredException("Order cannot be accepted before payment succeeds");
        }
        if (targetStatus == OrderStatus.PICKED_UP && order.getRiderId() == null) {
            throw new InvalidOrderTransitionException("Cannot pick up an order without an assigned rider");
        }

        Instant now = Instant.now();
        order.setStatus(targetStatus);
        applyLifecycleTimestamp(order, targetStatus, actor.userId(), trimToNull(reason), now);
        Order saved = orderRepository.save(order);

        recordHistory(saved, currentStatus, targetStatus, actor.userId(), actor.role(), trimToNull(reason), now);
        eventPublisher.publishEvent(new OrderStatusChangedEvent(
                saved.getId(), currentStatus, targetStatus, saved.getRiderId(), now
        ));

        if (targetStatus == OrderStatus.READY) {
            Restaurant restaurant = saved.getRestaurant();
            eventPublisher.publishEvent(new OrderReadyEvent(
                    saved.getId(),
                    restaurant.getId(),
                    restaurant.getLatitude(),
                    restaurant.getLongitude(),
                    now
            ));
        }

        return toResponse(saved);
    }

    @Transactional(readOnly = true)
    public List<OrderStatusHistoryResponse> getOrderHistory(AuthenticatedUser actor, UUID orderId) {
        Order order = getOrderEntity(orderId);
        ensureCanView(actor, order);
        return historyRepository.findByOrderIdOrderByChangedAtAsc(orderId)
                .stream()
                .map(OrderStatusHistoryResponse::from)
                .toList();
    }

    @Transactional
    public Order markPaymentSucceeded(UUID orderId, BigDecimal amount) {
        Order order = getOrderEntity(orderId);
        if (order.getPaymentStatus() == OrderPaymentStatus.SUCCEEDED) {
            return order;
        }
        if (amount == null) {
            throw new InvalidOrderRequestException("Payment amount is required for payment.succeeded");
        }
        if (amount.setScale(2, RoundingMode.HALF_UP).compareTo(order.getTotal()) != 0) {
            throw new InvalidOrderRequestException(
                    "Payment amount " + amount + " does not match order total " + order.getTotal()
            );
        }
        order.setPaymentStatus(OrderPaymentStatus.SUCCEEDED);
        return orderRepository.save(order);
    }

    @Transactional
    public Order markPaymentFailed(UUID orderId) {
        Order order = getOrderEntity(orderId);
        if (order.getPaymentStatus() == OrderPaymentStatus.PENDING) {
            order.setPaymentStatus(OrderPaymentStatus.FAILED);
            return orderRepository.save(order);
        }
        return order;
    }

    @Transactional
    public Order assignRider(UUID orderId, UUID riderId) {
        Order order = getOrderEntity(orderId);
        if (order.getStatus() != OrderStatus.READY) {
            throw new InvalidOrderTransitionException(
                    "Cannot assign rider when order is in status " + order.getStatus()
            );
        }
        if (order.getRiderId() != null) {
            throw new InvalidOrderTransitionException("Order already has an assigned rider");
        }
        order.setRiderId(riderId);
        return orderRepository.save(order);
    }

    @Transactional(readOnly = true)
    public long countActiveOrdersForRider(UUID riderId) {
        return orderRepository.countByRiderIdAndStatusIn(riderId, ACTIVE_RIDER_STATUSES);
    }

    private void ensureCanView(AuthenticatedUser actor, Order order) {
        boolean allowed = actor.role() == Role.ADMIN
                || order.getCustomer().getId().equals(actor.userId())
                || order.getRestaurant().getOwner().getId().equals(actor.userId())
                || (order.getRiderId() != null && order.getRiderId().equals(actor.userId()));
        if (!allowed) {
            throw new OrderAccessDeniedException("You do not have permission to view this order");
        }
    }

    private void ensureCanTransition(
            AuthenticatedUser actor,
            Order order,
            OrderStatus current,
            OrderStatus target
    ) {
        if (actor.role() == Role.ADMIN) {
            return;
        }
        boolean isCustomer = order.getCustomer().getId().equals(actor.userId());
        boolean isRestaurantOwner = order.getRestaurant().getOwner().getId().equals(actor.userId());
        boolean isAssignedRider = order.getRiderId() != null && order.getRiderId().equals(actor.userId());

        boolean allowed = switch (target) {
            case ACCEPTED, READY -> isRestaurantOwner;
            case PICKED_UP, DELIVERED -> isAssignedRider;
            case CANCELLED -> {
                if (current == OrderStatus.READY) {
                    yield isRestaurantOwner;
                }
                yield isCustomer || isRestaurantOwner;
            }
            case PLACED -> false;
        };

        if (!allowed) {
            throw new OrderAccessDeniedException(
                    "Role " + actor.role() + " is not allowed to transition order from " + current + " to " + target
            );
        }
    }

    private void applyLifecycleTimestamp(
            Order order,
            OrderStatus status,
            UUID actorId,
            String reason,
            Instant now
    ) {
        switch (status) {
            case ACCEPTED -> order.setAcceptedAt(now);
            case READY -> order.setReadyAt(now);
            case PICKED_UP -> order.setPickedUpAt(now);
            case DELIVERED -> order.setDeliveredAt(now);
            case CANCELLED -> {
                order.setCancelledAt(now);
                order.setCancelReason(reason);
                order.setCancelledBy(actorId);
            }
            case PLACED -> {
            }
        }
    }

    private DeliveryLocation resolveDeliveryLocation(UUID customerId, CreateOrderRequest request) {
        if (request.deliveryAddressId() != null) {
            UserAddress address = userAddressRepository.findByIdAndUserId(request.deliveryAddressId(), customerId)
                    .orElseThrow(() -> new UserAddressNotFoundException(request.deliveryAddressId(), customerId));
            String formatted = formatAddress(address);
            return new DeliveryLocation(formatted, address.getLatitude(), address.getLongitude());
        }

        String line = trimToNull(request.deliveryAddress());
        if (line == null || request.deliveryLatitude() == null || request.deliveryLongitude() == null) {
            throw new InvalidOrderRequestException(
                    "Provide either deliveryAddressId or deliveryAddress, deliveryLatitude, and deliveryLongitude"
            );
        }
        return new DeliveryLocation(line, request.deliveryLatitude(), request.deliveryLongitude());
    }

    private String formatAddress(UserAddress address) {
        StringBuilder sb = new StringBuilder(address.getAddressLine1());
        if (address.getAddressLine2() != null) {
            sb.append(", ").append(address.getAddressLine2());
        }
        sb.append(", ").append(address.getCity());
        if (address.getPostalCode() != null) {
            sb.append(" ").append(address.getPostalCode());
        }
        return sb.toString();
    }

    private List<OrderItemSpec> buildItemSpecs(UUID restaurantId, List<OrderItemRequest> requests) {
        Map<UUID, Integer> quantities = new LinkedHashMap<>();
        for (OrderItemRequest req : requests) {
            quantities.merge(req.menuItemId(), req.quantity(), Integer::sum);
        }

        List<MenuItem> menuItems = restaurantService.getMenuItemsForOrder(restaurantId, quantities.keySet());
        Map<UUID, MenuItem> menuById = menuItems.stream()
                .collect(Collectors.toMap(MenuItem::getId, item -> item));

        List<OrderItemSpec> specs = new ArrayList<>(quantities.size());
        for (Map.Entry<UUID, Integer> entry : quantities.entrySet()) {
            MenuItem menuItem = menuById.get(entry.getKey());
            if (menuItem == null) {
                throw new InvalidOrderRequestException("Menu item not found for restaurant: " + entry.getKey());
            }
            if (!menuItem.isAvailable()) {
                throw new InvalidOrderRequestException("Menu item is currently unavailable: " + menuItem.getName());
            }
            int qty = entry.getValue();
            BigDecimal unitPrice = menuItem.getPrice().setScale(2, RoundingMode.HALF_UP);
            BigDecimal lineTotal = unitPrice.multiply(BigDecimal.valueOf(qty)).setScale(2, RoundingMode.HALF_UP);
            specs.add(new OrderItemSpec(menuItem, unitPrice, qty, lineTotal));
        }
        return specs;
    }

    private void recordHistory(
            Order order,
            OrderStatus from,
            OrderStatus to,
            UUID actorId,
            Role actorRole,
            String reason,
            Instant changedAt
    ) {
        historyRepository.save(OrderStatusHistory.builder()
                .order(order)
                .fromStatus(from)
                .toStatus(to)
                .changedBy(actorId)
                .changedByRole(actorRole)
                .reason(reason)
                .changedAt(changedAt)
                .build());
    }

    private OrderResponse toResponse(Order order) {
        List<OrderItemResponse> items = orderItemRepository.findByOrderId(order.getId())
                .stream()
                .map(OrderItemResponse::from)
                .toList();
        return OrderResponse.from(order, items);
    }

    private String normalizeIdempotencyKey(String key) {
        if (key == null || key.isBlank()) {
            throw new InvalidOrderRequestException("Idempotency-Key header must not be blank");
        }
        String trimmed = key.trim();
        if (trimmed.length() > 128) {
            throw new InvalidOrderRequestException("Idempotency-Key must be at most 128 characters");
        }
        return trimmed;
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    public record CreateOrderResult(OrderResponse order, boolean replayed) {
    }

    private record DeliveryLocation(String address, Double latitude, Double longitude) {
    }

    private record OrderItemSpec(MenuItem menuItem, BigDecimal unitPrice, int quantity, BigDecimal lineTotal) {
    }
}
