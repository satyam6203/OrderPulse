package com.OrderPulse.Rider.Repository;

import com.OrderPulse.Rider.Enums.RiderStatus;
import com.OrderPulse.Rider.Models.Rider;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RiderRepository extends JpaRepository<Rider, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM Rider r WHERE r.id = :id")
    Optional<Rider> findByIdForUpdate(@Param("id") UUID id);

    List<Rider> findByStatusAndLastLocationAtBefore(RiderStatus status, Instant cutoff);

    @Modifying(flushAutomatically = true)
    @Query("""
            UPDATE Rider r
            SET r.status = com.OrderPulse.Rider.Enums.RiderStatus.OFFLINE, r.updatedAt = :now
            WHERE r.status = com.OrderPulse.Rider.Enums.RiderStatus.ONLINE
              AND (r.lastLocationAt IS NULL OR r.lastLocationAt < :cutoff)
            """)
    int markStaleRidersOffline(@Param("cutoff") Instant cutoff, @Param("now") Instant now);

    /**
     * Targeted location update that intentionally leaves the optimistic-lock @Version
     * column untouched so high-frequency pings never collide with dispatch accepts.
     */
    @Modifying
    @Query("""
            UPDATE Rider r
            SET r.latitude = :latitude,
                r.longitude = :longitude,
                r.lastLocationAt = :lastLocationAt,
                r.status = :status,
                r.updatedAt = :lastLocationAt
            WHERE r.id = :id
            """)
    int updateLocationWithoutVersion(
            @Param("id") UUID id,
            @Param("latitude") double latitude,
            @Param("longitude") double longitude,
            @Param("lastLocationAt") Instant lastLocationAt,
            @Param("status") RiderStatus status
    );
}
