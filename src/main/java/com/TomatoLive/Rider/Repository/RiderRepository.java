package com.TomatoLive.Rider.Repository;

import com.TomatoLive.Rider.Enums.RiderStatus;
import com.TomatoLive.Rider.Models.Rider;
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
            SET r.status = com.TomatoLive.Rider.Enums.RiderStatus.OFFLINE, r.updatedAt = :now
            WHERE r.status = com.TomatoLive.Rider.Enums.RiderStatus.ONLINE
              AND (r.lastLocationAt IS NULL OR r.lastLocationAt < :cutoff)
            """)
    int markStaleRidersOffline(@Param("cutoff") Instant cutoff, @Param("now") Instant now);
}
