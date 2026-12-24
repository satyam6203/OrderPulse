package com.OrderPulse.Ai.Repository;

import com.OrderPulse.Ai.Entity.SupportConversationEntry;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface SupportConversationRepository extends JpaRepository<SupportConversationEntry, UUID> {

    Page<SupportConversationEntry> findByUserIdOrderByCreatedAtDesc(UUID userId, Pageable pageable);

    Page<SupportConversationEntry> findByUserIdAndOrderIdOrderByCreatedAtDesc(
            UUID userId,
            UUID orderId,
            Pageable pageable
    );
}
