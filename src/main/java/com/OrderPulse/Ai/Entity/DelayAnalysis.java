package com.OrderPulse.Ai.Entity;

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
import jakarta.persistence.UniqueConstraint;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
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

@Entity
@Table(
        name = "delay_analyses",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_delay_analyses_order_event",
                        columnNames = {"order_id", "event_reference"}
                )
        },
        indexes = {
                @Index(name = "idx_delay_analyses_order_id", columnList = "order_id"),
                @Index(name = "idx_delay_analyses_reason_analyzed", columnList = "reason, analyzed_at"),
                @Index(name = "idx_delay_analyses_analyzed_at", columnList = "analyzed_at")
        }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
public class DelayAnalysis {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @EqualsAndHashCode.Include
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @NotNull
    @Column(name = "order_id", nullable = false)
    private UUID orderId;

    @Column(name = "restaurant_id")
    private UUID restaurantId;

    @NotBlank
    @Size(max = 120)
    @Column(name = "event_reference", nullable = false, length = 120)
    private String eventReference;

    @Size(max = 30)
    @Column(name = "order_status", length = 30)
    private String orderStatus;

    @Column(name = "delay_detected", nullable = false)
    private boolean delayDetected;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "reason", nullable = false, length = 40)
    private DelayReason reason;

    @NotNull
    @DecimalMin("0.0")
    @DecimalMax("1.0")
    @Column(name = "confidence", nullable = false)
    private Double confidence;

    @NotBlank
    @Size(max = 1000)
    @Column(name = "explanation", nullable = false, length = 1000)
    private String explanation;

    @NotBlank
    @Size(max = 500)
    @Column(name = "recommended_action", nullable = false, length = 500)
    private String recommendedAction;

    @NotBlank
    @Size(max = 40)
    @Column(name = "analysis_source", nullable = false, length = 40)
    private String analysisSource;

    @Column(name = "verified_facts", length = 1000)
    private String verifiedFacts;

    @Column(name = "analyzed_at", nullable = false, updatable = false)
    private Instant analyzedAt;

    @PrePersist
    protected void onCreate() {
        if (this.analyzedAt == null) {
            this.analyzedAt = Instant.now();
        }
        if (this.reason == null) {
            this.reason = DelayReason.UNKNOWN;
        }
    }
}
