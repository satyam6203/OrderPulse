package com.OrderPulse.Ai.Repository;

import com.OrderPulse.Ai.Entity.DelayAnalysis;
import com.OrderPulse.Ai.Entity.DelayReason;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DelayAnalysisRepository extends JpaRepository<DelayAnalysis, UUID> {

    Optional<DelayAnalysis> findByOrderIdAndEventReference(UUID orderId, String eventReference);

    boolean existsByOrderIdAndEventReference(UUID orderId, String eventReference);

    List<DelayAnalysis> findByOrderIdOrderByAnalyzedAtDesc(UUID orderId);

    Page<DelayAnalysis> findByDelayDetectedTrueOrderByAnalyzedAtDesc(Pageable pageable);

    Page<DelayAnalysis> findByReasonOrderByAnalyzedAtDesc(DelayReason reason, Pageable pageable);

    List<DelayAnalysis> findByDelayDetectedTrueAndAnalyzedAtAfter(Instant since);

    long countByDelayDetectedTrueAndAnalyzedAtAfter(Instant since);
}
