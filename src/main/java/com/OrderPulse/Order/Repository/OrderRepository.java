package com.OrderPulse.Order.Repository;

import com.OrderPulse.Order.Enums.OrderStatus;
import com.OrderPulse.Order.Models.Order;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OrderRepository extends JpaRepository<Order, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM Order o WHERE o.id = :id")
    Optional<Order> findByIdForUpdate(@Param("id") UUID id);

    Optional<Order> findByCustomerIdAndIdempotencyKey(UUID customerId, String idempotencyKey);

    Page<Order> findByCustomerId(UUID customerId, Pageable pageable);

    Page<Order> findByCustomerIdAndStatus(UUID customerId, OrderStatus status, Pageable pageable);

    Page<Order> findByRestaurantOwnerId(UUID ownerId, Pageable pageable);

    Page<Order> findByRestaurantOwnerIdAndStatus(UUID ownerId, OrderStatus status, Pageable pageable);

    Page<Order> findByRiderId(UUID riderId, Pageable pageable);

    Page<Order> findByRiderIdAndStatus(UUID riderId, OrderStatus status, Pageable pageable);

    List<Order> findByRiderIdAndStatusIn(UUID riderId, Collection<OrderStatus> statuses);

    Page<Order> findByStatus(OrderStatus status, Pageable pageable);

    List<Order> findByStatusAndRiderIdIsNull(OrderStatus status);

    long countByStatusAndRiderIdIsNull(OrderStatus status);

    long countByRiderIdAndStatusIn(UUID riderId, Collection<OrderStatus> statuses);

    Optional<Order> findFirstByCustomerIdAndStatusNotInOrderByPlacedAtDesc(
            UUID customerId,
            Collection<OrderStatus> terminalStatuses
    );
}
