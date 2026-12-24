package com.OrderPulse.Payment.Repository;

import com.OrderPulse.Payment.Models.PaymentEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface PaymentEventRepository extends JpaRepository<PaymentEvent, UUID> {

    boolean existsByProviderEventId(String providerEventId);

    boolean existsByOrderId(UUID orderId);
}
