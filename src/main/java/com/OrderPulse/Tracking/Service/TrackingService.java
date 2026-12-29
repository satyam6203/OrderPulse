package com.OrderPulse.Tracking.Service;

import com.OrderPulse.Auth.DTO.AuthenticatedUser;
import com.OrderPulse.Location.Events.RiderLocationUpdatedEvent;
import com.OrderPulse.Location.Models.RiderLocation;
import com.OrderPulse.Location.Service.LocationService;
import com.OrderPulse.Order.Enums.OrderStatus;
import com.OrderPulse.Order.Events.OrderStatusChangedEvent;
import com.OrderPulse.Order.Exception.OrderAccessDeniedException;
import com.OrderPulse.Order.Exception.OrderNotFoundException;
import com.OrderPulse.Order.Models.Order;
import com.OrderPulse.Order.Repository.OrderRepository;
import com.OrderPulse.Tracking.DTO.TrackingEventPayload;
import com.OrderPulse.User.Enums.Role;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Service
@Slf4j
@RequiredArgsConstructor
public class TrackingService {

    private static final long SSE_TIMEOUT_MS = 30L * 60L * 1000L; // 30 minutes
    private static final int SSE_LANES = 8;
    private static final Set<OrderStatus> TRACKABLE_RIDER_STATUSES = EnumSet.of(
            OrderStatus.READY,
            OrderStatus.PICKED_UP
    );

    private final OrderRepository orderRepository;
    private final LocationService locationService;
    private final EtaCalculator etaCalculator;

    private final ConcurrentHashMap<UUID, CopyOnWriteArrayList<SseEmitter>> subscribers = new ConcurrentHashMap<>();
    private final ExecutorService[] lanes = new ExecutorService[SSE_LANES];

    @PostConstruct
    void initLanes() {
        for (int i = 0; i < SSE_LANES; i++) {
            final int laneId = i;
            lanes[i] = Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "sse-lane-" + laneId);
                t.setDaemon(true);
                return t;
            });
        }
    }

    @PreDestroy
    void shutdownLanes() {
        for (ExecutorService lane : lanes) {
            if (lane != null) {
                lane.shutdownNow();
            }
        }
    }

    @Transactional(readOnly = true)
    public SseEmitter subscribe(AuthenticatedUser actor, UUID orderId) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new OrderNotFoundException(orderId));
        ensureCanTrack(actor, order);

        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        CopyOnWriteArrayList<SseEmitter> list = subscribers.computeIfAbsent(orderId, k -> new CopyOnWriteArrayList<>());
        list.add(emitter);

        Runnable cleanup = () -> removeEmitter(orderId, emitter);
        emitter.onCompletion(cleanup);
        emitter.onTimeout(cleanup);
        emitter.onError(ex -> cleanup.run());

        TrackingEventPayload snapshot = buildPayload("snapshot", order, Instant.now());
        dispatchAsync(orderId, () -> sendToEmitter(orderId, emitter, snapshot));

        return emitter;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public void onOrderStatusChanged(OrderStatusChangedEvent event) {
        List<SseEmitter> list = subscribers.get(event.orderId());
        if (list == null || list.isEmpty()) {
            return;
        }
        orderRepository.findById(event.orderId()).ifPresent(order -> {
            TrackingEventPayload payload = buildPayload("status", order, event.changedAt());
            broadcast(event.orderId(), payload);
        });
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public void onRiderLocationUpdated(RiderLocationUpdatedEvent event) {
        if (subscribers.isEmpty()) {
            return;
        }
        List<Order> activeOrders = orderRepository.findByRiderIdAndStatusIn(
                event.riderId(), TRACKABLE_RIDER_STATUSES
        );
        RiderLocation loc = new RiderLocation(event.riderId(), event.latitude(), event.longitude(), event.updatedAt());

        for (Order order : activeOrders) {
            List<SseEmitter> list = subscribers.get(order.getId());
            if (list == null || list.isEmpty()) {
                continue;
            }
            TrackingEventPayload payload = buildPayload("location", order, loc, event.updatedAt());
            broadcast(order.getId(), payload);
        }
    }

    public int getSubscriberCount(UUID orderId) {
        List<SseEmitter> list = subscribers.get(orderId);
        return list == null ? 0 : list.size();
    }

    private TrackingEventPayload buildPayload(String type, Order order, Instant now) {
        RiderLocation riderLocation = order.getRiderId() != null
                ? locationService.getLocation(order.getRiderId()).orElse(null)
                : null;
        return buildPayload(type, order, riderLocation, now);
    }

    private TrackingEventPayload buildPayload(String type, Order order, RiderLocation riderLocation, Instant now) {
        int etaMinutes = etaCalculator.estimateMinutes(order, riderLocation, now);
        Instant estimatedDeliveryAt = switch (order.getStatus()) {
            case DELIVERED -> order.getDeliveredAt();
            case CANCELLED -> order.getCancelledAt();
            default -> now.plus(etaMinutes, ChronoUnit.MINUTES);
        };

        return new TrackingEventPayload(
                type,
                order.getId(),
                order.getStatus(),
                order.getRiderId(),
                riderLocation != null ? riderLocation.latitude() : null,
                riderLocation != null ? riderLocation.longitude() : null,
                etaMinutes,
                estimatedDeliveryAt,
                now
        );
    }

    private void broadcast(UUID orderId, TrackingEventPayload payload) {
        dispatchAsync(orderId, () -> {
            List<SseEmitter> list = subscribers.get(orderId);
            if (list == null) {
                return;
            }
            for (SseEmitter emitter : list) {
                sendToEmitter(orderId, emitter, payload);
            }
        });
    }

    private void dispatchAsync(UUID orderId, Runnable task) {
        ExecutorService lane = lanes[Math.floorMod(orderId.hashCode(), SSE_LANES)];
        if (lane != null && !lane.isShutdown()) {
            lane.submit(task);
        } else {
            task.run();
        }
    }

    private void sendToEmitter(UUID orderId, SseEmitter emitter, TrackingEventPayload payload) {
        try {
            emitter.send(SseEmitter.event()
                    .name(payload.type())
                    .data(payload));
        } catch (IOException | IllegalStateException ex) {
            log.debug("Closing dead SSE subscriber for order {}", orderId);
            removeEmitter(orderId, emitter);
        }
    }

    private void removeEmitter(UUID orderId, SseEmitter emitter) {
        List<SseEmitter> list = subscribers.get(orderId);
        if (list != null) {
            list.remove(emitter);
            if (list.isEmpty()) {
                subscribers.remove(orderId, list);
            }
        }
    }

    private void ensureCanTrack(AuthenticatedUser actor, Order order) {
        boolean allowed = actor.role() == Role.ADMIN
                || order.getCustomer().getId().equals(actor.userId())
                || order.getRestaurant().getOwner().getId().equals(actor.userId())
                || (order.getRiderId() != null && order.getRiderId().equals(actor.userId()));
        if (!allowed) {
            throw new OrderAccessDeniedException("You do not have permission to track this order");
        }
    }
}
