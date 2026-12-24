package com.OrderPulse.Ai.Entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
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
        name = "support_conversation_history",
        indexes = {
                @Index(name = "idx_support_history_user_created", columnList = "user_id, created_at"),
                @Index(name = "idx_support_history_order_id", columnList = "order_id")
        }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
public class SupportConversationEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @EqualsAndHashCode.Include
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @NotNull
    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @NotNull
    @Column(name = "order_id", nullable = false)
    private UUID orderId;

    @NotBlank
    @Size(max = 500)
    @Column(name = "question", nullable = false, length = 500)
    private String question;

    @NotBlank
    @Size(max = 2000)
    @Column(name = "answer", nullable = false, length = 2000)
    private String answer;

    @Size(max = 30)
    @Column(name = "order_status", length = 30)
    private String orderStatus;

    @Column(name = "eta_minutes")
    private Integer etaMinutes;

    @NotBlank
    @Size(max = 40)
    @Column(name = "source", nullable = false, length = 40)
    private String source;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    protected void onCreate() {
        if (this.createdAt == null) {
            this.createdAt = Instant.now();
        }
    }
}
