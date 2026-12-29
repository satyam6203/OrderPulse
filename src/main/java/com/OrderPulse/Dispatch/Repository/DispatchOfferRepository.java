package com.OrderPulse.Dispatch.Repository;

import com.OrderPulse.Dispatch.Enums.OfferStatus;
import com.OrderPulse.Dispatch.Models.DispatchOffer;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DispatchOfferRepository extends JpaRepository<DispatchOffer, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT d FROM DispatchOffer d WHERE d.id = :id")
    Optional<DispatchOffer> findByIdForUpdate(@Param("id") UUID id);

    List<DispatchOffer> findByRiderIdAndStatusAndExpiresAtAfterOrderByOfferedAtAsc(
            UUID riderId,
            OfferStatus status,
            Instant now
    );

    List<DispatchOffer> findByOrderId(UUID orderId);

    List<DispatchOffer> findByStatusAndExpiresAtLessThanEqual(OfferStatus status, Instant now);

    boolean existsByOrderIdAndStatusAndExpiresAtAfter(UUID orderId, OfferStatus status, Instant now);

    long countByRiderIdAndStatusAndExpiresAtAfter(UUID riderId, OfferStatus status, Instant now);

    @Query("""
            SELECT d.riderId, COUNT(d)
            FROM DispatchOffer d
            WHERE d.riderId IN :riderIds
              AND d.status = com.OrderPulse.Dispatch.Enums.OfferStatus.PENDING
              AND d.expiresAt > :now
            GROUP BY d.riderId
            """)
    List<Object[]> countPendingOffersByRiderIds(
            @Param("riderIds") Collection<UUID> riderIds,
            @Param("now") Instant now
    );

    @Modifying(flushAutomatically = true)
    @Query("""
            UPDATE DispatchOffer d
            SET d.status = com.OrderPulse.Dispatch.Enums.OfferStatus.SUPERSEDED, d.respondedAt = :now
            WHERE d.orderId = :orderId
              AND d.status = com.OrderPulse.Dispatch.Enums.OfferStatus.PENDING
              AND d.id <> :acceptedOfferId
            """)
    int supersedeOtherPendingOffers(
            @Param("orderId") UUID orderId,
            @Param("acceptedOfferId") UUID acceptedOfferId,
            @Param("now") Instant now
    );

    @Modifying(flushAutomatically = true)
    @Query("""
            UPDATE DispatchOffer d
            SET d.status = com.OrderPulse.Dispatch.Enums.OfferStatus.SUPERSEDED, d.respondedAt = :now
            WHERE d.orderId = :orderId
              AND d.status = com.OrderPulse.Dispatch.Enums.OfferStatus.PENDING
            """)
    int supersedePendingOffers(@Param("orderId") UUID orderId, @Param("now") Instant now);
}
