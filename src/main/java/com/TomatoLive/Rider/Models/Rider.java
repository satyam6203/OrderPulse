package com.TomatoLive.Rider.Models;

import com.TomatoLive.Rider.Enums.RiderStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/**
 * Uses the same UUID as the corresponding User account (role = RIDER),
 * so JWT subject, riderId in API routes, and Order.riderId always match.
 */
@Entity
@Table(
        name = "riders",
        indexes = {
                @Index(name = "idx_riders_status_last_location", columnList = "status, last_location_at")
        }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
public class Rider {

    @Id
    @EqualsAndHashCode.Include
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @NotNull
    @Min(1)
    @Max(10)
    @Builder.Default
    @Column(name = "capacity", nullable = false)
    private Integer capacity = 2;

    @NotNull
    @Min(0)
    @Builder.Default
    @Column(name = "active_order_count", nullable = false)
    private Integer activeOrderCount = 0;

    @NotNull
    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private RiderStatus status = RiderStatus.OFFLINE;

    @DecimalMin("-90.0")
    @DecimalMax("90.0")
    @Column(name = "latitude")
    private Double latitude;

    @DecimalMin("-180.0")
    @DecimalMax("180.0")
    @Column(name = "longitude")
    private Double longitude;

    @Column(name = "last_location_at")
    private Instant lastLocationAt;

    @Size(max = 40)
    @Column(name = "vehicle_type", length = 40)
    private String vehicleType;

    @Builder.Default
    @Column(name = "is_eval_actor", nullable = false)
    private boolean evalActor = false;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version")
    private Long version;

    @PrePersist
    protected void onCreate() {
        Instant now = Instant.now();
        if (this.createdAt == null) {
            this.createdAt = now;
        }
        if (this.capacity == null) {
            this.capacity = 2;
        }
        if (this.activeOrderCount == null) {
            this.activeOrderCount = 0;
        }
        if (this.status == null) {
            this.status = RiderStatus.OFFLINE;
        }
        this.updatedAt = now;
    }

    @PreUpdate
    protected void onUpdate() {
        this.updatedAt = Instant.now();
    }

    public boolean hasCapacity() {
        return this.activeOrderCount < this.capacity;
    }
}
