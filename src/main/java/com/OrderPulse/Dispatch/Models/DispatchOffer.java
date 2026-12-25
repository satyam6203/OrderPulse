package com.OrderPulse.Dispatch.Models;

import com.OrderPulse.Dispatch.Enums.OfferStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(
        name = "dispatch_offers",
        indexes = {
                @Index(name = "idx_dispatch_offers_rider_status", columnList = "rider_id, status, expires_at"),
                @Index(name = "idx_dispatch_offers_order_status", columnList = "order_id, status"),
                @Index(name = "idx_dispatch_offers_status_expires", columnList = "status, expires_at")
        }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
public class DispatchOffer {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @EqualsAndHashCode.Include
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @NotNull
    @Column(name = "order_id", nullable = false)
    private UUID orderId;

    @NotNull
    @Column(name = "rider_id", nullable = false)
    private UUID riderId;

    @NotNull
    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private OfferStatus status = OfferStatus.PENDING;

    @Column(name = "distance_km")
    private Double distanceKm;

    @Builder.Default
    @Column(name = "batched", nullable = false)
    private boolean batched = false;

    @Column(name = "batched_with_order_id")
    private UUID batchedWithOrderId;

    @Column(name = "surge_multiplier")
    private Double surgeMultiplier;

    @Column(name = "offered_at", nullable = false, updatable = false)
    private Instant offeredAt;

    @NotNull
    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "responded_at")
    private Instant respondedAt;

    @Version
    @Column(name = "version")
    private Long version;

    @PrePersist
    protected void onCreate() {
        if (this.offeredAt == null) {
            this.offeredAt = Instant.now();
        }
        if (this.status == null) {
            this.status = OfferStatus.PENDING;
        }
    }
}
