package com.OrderPulse.Auth.Repository;

import com.OrderPulse.Auth.Enums.AuthEventType;
import com.OrderPulse.Auth.Models.AuthAuditLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface AuthAuditLogRepository extends JpaRepository<AuthAuditLog, UUID> {

    Page<AuthAuditLog> findByUserIdOrderByCreatedAtDesc(UUID userId, Pageable pageable);

    List<AuthAuditLog> findTop50ByEventTypeOrderByCreatedAtDesc(AuthEventType eventType);
}
