package com.OrderPulse.Order.Repository;

import com.OrderPulse.Order.Enums.OrderStatus;
import com.OrderPulse.Order.Models.Order;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface OrderRepository extends JpaRepository<Order, UUID> {

    Optional<Order> findByCustomerIdAndIdempotencyKey(UUID customerId, String idempotencyKey);

    Page<Order> findByCustomerId(UUID customerId, Pageable pageable);

    Page<Order> findByCustomerIdAndStatus(UUID customerId, OrderStatus status, Pageable pageable);

    Page<Order> findByRestaurantOwnerId(UUID ownerId, Pageable pageable);

    Page<Order> findByRestaurantOwnerIdAndStatus(UUID ownerId, OrderStatus status, Pageable pageable);

    Page<Order> findByRiderId(UUID riderId, Pageable pageable);

    Page<Order> findByRiderIdAndStatus(UUID riderId, OrderStatus status, Pageable pageable);

    Page<Order> findByStatus(OrderStatus status, Pageable pageable);

    long countByRiderIdAndStatusIn(UUID riderId, java.util.Collection<OrderStatus> statuses);
}
