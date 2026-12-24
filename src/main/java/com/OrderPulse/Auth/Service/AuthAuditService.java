package com.OrderPulse.Auth.Service;

import com.OrderPulse.Auth.Enums.AuthEventType;
import com.OrderPulse.Auth.Models.AuthAuditLog;
import com.OrderPulse.Auth.Repository.AuthAuditLogRepository;
import com.OrderPulse.User.Models.User;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AuthAuditService {

    private final AuthAuditLogRepository auditLogRepository;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(
            User user,
            String email,
            AuthEventType eventType,
            boolean success,
            String failureReason,
            String ipAddress,
            String userAgent
    ) {
        saveEntry(user, email, eventType, success, failureReason, ipAddress, userAgent);
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public void recordInCurrentTransaction(
            User user,
            String email,
            AuthEventType eventType,
            boolean success,
            String failureReason,
            String ipAddress,
            String userAgent
    ) {
        saveEntry(user, email, eventType, success, failureReason, ipAddress, userAgent);
    }

    private void saveEntry(
            User user,
            String email,
            AuthEventType eventType,
            boolean success,
            String failureReason,
            String ipAddress,
            String userAgent
    ) {
        AuthAuditLog entry = AuthAuditLog.builder()
                .user(user)
                .email(email != null ? email : (user != null ? user.getEmail() : null))
                .eventType(eventType)
                .success(success)
                .failureReason(truncate(failureReason, 255))
                .ipAddress(truncate(ipAddress, 45))
                .userAgent(truncate(userAgent, 255))
                .build();
        auditLogRepository.save(entry);
    }

    private String truncate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength);
    }
}
