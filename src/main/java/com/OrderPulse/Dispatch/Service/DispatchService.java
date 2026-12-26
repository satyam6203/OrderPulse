package com.OrderPulse.Dispatch.Service;

import com.OrderPulse.Auth.DTO.AuthenticatedUser;
import com.OrderPulse.Common.Config.AppProperties;
import com.OrderPulse.Common.GeoUtils;
import com.OrderPulse.Dispatch.DTO.AcceptOfferResponse;
import com.OrderPulse.Dispatch.DTO.OfferSummary;
import com.OrderPulse.Dispatch.DTO.RiderOffersResponse;
import com.OrderPulse.Dispatch.DTO.SurgeStatusResponse;
import com.OrderPulse.Dispatch.Enums.OfferStatus;
import com.OrderPulse.Dispatch.Exception.OfferConflictException;
import com.OrderPulse.Dispatch.Exception.OfferNotFoundException;
import com.OrderPulse.Dispatch.Models.DispatchOffer;
import com.OrderPulse.Dispatch.Repository.DispatchOfferRepository;
import com.OrderPulse.Location.Models.NearbyRider;
import com.OrderPulse.Location.Service.LocationService;
import com.OrderPulse.Order.Enums.OrderStatus;
import com.OrderPulse.Order.Events.OrderStatusChangedEvent;
import com.OrderPulse.Order.Exception.OrderNotFoundException;
import com.OrderPulse.Order.Models.Order;
import com.OrderPulse.Order.Repository.OrderRepository;
import com.OrderPulse.Restaurant.Models.Restaurant;
import com.OrderPulse.Rider.Exception.RiderAccessDeniedException;
import com.OrderPulse.Rider.Exception.RiderNotFoundException;
import com.OrderPulse.Rider.Models.Rider;
import com.OrderPulse.Rider.Repository.RiderRepository;
import com.OrderPulse.User.Enums.Role;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
@Slf4j
@RequiredArgsConstructor
public class DispatchService {

    private static final double BATCH_PICKUP_MAX_KM = 1.5;
    private static final double BATCH_DROPOFF_MAX_KM = 2.5;
    private static final double BATCH_DISTANCE_BONUS_KM = 1.5;
    private static final Set<OrderStatus> ACTIVE_BATCHABLE_STATUSES = EnumSet.of(
            OrderStatus.READY,
            OrderStatus.PICKED_UP
    );

    private final DispatchOfferRepository offerRepository;
    private final OrderRepository orderRepository;
    private final RiderRepository riderRepository;
    private final LocationService locationService;
    private final DispatchQueueWorker dispatchQueueWorker;
    private final ApplicationEventPublisher eventPublisher;
    private final AppProperties appProperties;

    @Transactional
    public Optional<DispatchOffer> dispatchOrder(UUID orderId) {
        Order order = orderRepository.findByIdForUpdate(orderId).orElse(null);
        if (order == null || order.getStatus() != OrderStatus.READY || order.getRiderId() != null) {
            return Optional.empty();
        }

        Instant now = Instant.now();
        if (offerRepository.existsByOrderIdAndStatusAndExpiresAtAfter(orderId, OfferStatus.PENDING, now)) {
            return Optional.empty();
        }

        // Exclude riders who already timed out in the current round;
        // keep riders rejected only for capacity eligible.
        Set<UUID> expiredExcluded = new HashSet<>();
        for (DispatchOffer prev : offerRepository.findByOrderId(orderId)) {
            if (prev.getStatus() == OfferStatus.EXPIRED || prev.getStatus() == OfferStatus.PENDING) {
                expiredExcluded.add(prev.getRiderId());
            }
        }

        SurgeStatusResponse surge = computeSurgeStatus();
        CandidateSelection chosen = findAndLockBestAvailableRider(
                order, expiredExcluded, surge.effectiveInitialRadiusKm(), now
        );

        // If every eligible rider in range has already been tried (timed out), start a new round
        if (chosen == null && !expiredExcluded.isEmpty()) {
            log.debug("All eligible riders tried for order {}; starting new dispatch round", orderId);
            chosen = findAndLockBestAvailableRider(
                    order, Set.of(), surge.effectiveInitialRadiusKm(), now
            );
        }

        if (chosen == null) {
            log.debug("No available rider currently found for order {} (will retry on sweep)", orderId);
            return Optional.empty();
        }

        DispatchOffer offer = DispatchOffer.builder()
                .orderId(orderId)
                .riderId(chosen.rider().riderId())
                .status(OfferStatus.PENDING)
                .distanceKm(chosen.rider().distanceKm())
                .batched(chosen.batched())
                .batchedWithOrderId(chosen.batchedWithOrderId())
                .surgeMultiplier(surge.surgeMultiplier())
                .offeredAt(now)
                .expiresAt(now.plusSeconds(appProperties.getDispatch().getOfferTimeoutSeconds()))
                .build();

        DispatchOffer saved = offerRepository.save(offer);
        log.info("Offered order {} to rider {} ({} km, batched={}, surge={}x, expires at {})",
                orderId, chosen.rider().riderId(), String.format("%.2f", chosen.rider().distanceKm()),
                saved.isBatched(), surge.surgeMultiplier(), saved.getExpiresAt());
        return Optional.of(saved);
    }

    /**
     * Atomically accepts a dispatch offer using deterministic lock ordering
     * (Order -> Rider -> DispatchOffer) so parallel accepts never double-assign
     * an order or exceed rider capacity.
     */
    @Transactional(noRollbackFor = OfferConflictException.class)
    public AcceptOfferResponse acceptOffer(AuthenticatedUser actor, UUID riderId, UUID offerId) {
        if (!actor.userId().equals(riderId) && actor.role() != Role.ADMIN) {
            throw new RiderAccessDeniedException("You can only accept offers assigned to your rider account");
        }

        DispatchOffer unlocked = offerRepository.findById(offerId)
                .orElseThrow(() -> new OfferNotFoundException(offerId));

        if (!unlocked.getRiderId().equals(riderId)) {
            throw new RiderAccessDeniedException("This offer does not belong to rider " + riderId);
        }

        UUID orderId = unlocked.getOrderId();

        // Deterministic lock order prevents deadlocks under heavy concurrent dispatch
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new OrderNotFoundException(orderId));
        Rider rider = riderRepository.findByIdForUpdate(riderId)
                .orElseThrow(() -> new RiderNotFoundException(riderId));
        DispatchOffer offer = offerRepository.findByIdForUpdate(offerId)
                .orElseThrow(() -> new OfferNotFoundException(offerId));

        Instant now = Instant.now();

        if (offer.getStatus() == OfferStatus.ACCEPTED && offer.getRiderId().equals(riderId)) {
            // Idempotent repeat accept by the same rider: return 200 without counting capacity twice
            return new AcceptOfferResponse(
                    offer.getId(),
                    orderId,
                    riderId,
                    offer.getStatus(),
                    offer.isBatched(),
                    offer.getBatchedWithOrderId(),
                    offer.getSurgeMultiplier(),
                    offer.getRespondedAt() != null ? offer.getRespondedAt() : now
            );
        }

        if (offer.getStatus() != OfferStatus.PENDING) {
            throw new OfferConflictException("OFFER_NOT_ACTIVE",
                    "Offer is no longer pending (current status: " + offer.getStatus() + ")");
        }

        if (!offer.getExpiresAt().isAfter(now)) {
            offer.setStatus(OfferStatus.EXPIRED);
            offer.setRespondedAt(now);
            offerRepository.save(offer);
            dispatchQueueWorker.enqueueAfterCommit(orderId);
            throw new OfferConflictException("OFFER_EXPIRED", "Offer has expired and moved to the next rider");
        }

        if (order.getStatus() != OrderStatus.READY || order.getRiderId() != null) {
            offer.setStatus(OfferStatus.SUPERSEDED);
            offer.setRespondedAt(now);
            offerRepository.save(offer);
            throw new OfferConflictException("ORDER_ALREADY_ASSIGNED",
                    "Order is no longer available for assignment");
        }

        if (!rider.hasCapacity()) {
            offer.setStatus(OfferStatus.REJECTED);
            offer.setRespondedAt(now);
            offerRepository.save(offer);
            dispatchQueueWorker.enqueueAfterCommit(orderId);
            throw new OfferConflictException("RIDER_AT_CAPACITY",
                    "Rider is already at maximum carrying capacity (" + rider.getCapacity() + ")");
        }

        offer.setStatus(OfferStatus.ACCEPTED);
        offer.setRespondedAt(now);
        offerRepository.save(offer);

        order.setRiderId(riderId);
        orderRepository.save(order);

        rider.setActiveOrderCount(rider.getActiveOrderCount() + 1);
        riderRepository.save(rider);

        offerRepository.supersedeOtherPendingOffers(orderId, offerId, now);

        eventPublisher.publishEvent(new OrderStatusChangedEvent(
                orderId, order.getStatus(), order.getStatus(), riderId, now
        ));

        return new AcceptOfferResponse(
                offer.getId(),
                orderId,
                riderId,
                offer.getStatus(),
                offer.isBatched(),
                offer.getBatchedWithOrderId(),
                offer.getSurgeMultiplier(),
                now
        );
    }

    @Transactional(readOnly = true)
    public SurgeStatusResponse computeSurgeStatus() {
        AppProperties.Dispatch dispatch = appProperties.getDispatch();
        long waitingReady = orderRepository.countByStatusAndRiderIdIsNull(OrderStatus.READY);
        int onlineRiders = locationService.getActiveIndexedCount();
        double ratio = (double) waitingReady / Math.max(1, onlineRiders);
        double rawMultiplier = ratio <= 0.5 ? 1.0 : Math.min(2.5, 1.0 + (ratio - 0.5) * 0.5);
        double multiplier = Math.round(rawMultiplier * 100.0) / 100.0;
        boolean surgeActive = multiplier > 1.25;

        double effectiveRadius = Math.min(
                dispatch.getMaxRadiusKm(),
                dispatch.getInitialRadiusKm() * (surgeActive ? multiplier : 1.0)
        );
        // Offer timeout is strictly fixed (30s default); surge adjusts search radius only
        long effectiveTimeout = dispatch.getOfferTimeoutSeconds();

        return new SurgeStatusResponse(
                multiplier,
                surgeActive,
                waitingReady,
                onlineRiders,
                Math.round(effectiveRadius * 100.0) / 100.0,
                effectiveTimeout
        );
    }

    @Transactional(readOnly = true)
    public RiderOffersResponse getActiveOffersForRider(AuthenticatedUser actor, UUID riderId) {
        if (!actor.userId().equals(riderId) && actor.role() != Role.ADMIN) {
            throw new RiderAccessDeniedException("You can only view offers assigned to your rider account");
        }
        Instant now = Instant.now();
        List<OfferSummary> summaries = offerRepository
                .findByRiderIdAndStatusAndExpiresAtAfterOrderByOfferedAtAsc(riderId, OfferStatus.PENDING, now)
                .stream()
                .map(o -> new OfferSummary(o.getId(), o.getOrderId()))
                .toList();
        return new RiderOffersResponse(summaries);
    }

    @Scheduled(fixedDelay = 2000)
    @Transactional
    public int expireStaleOffers() {
        Instant now = Instant.now();
        List<DispatchOffer> expired = offerRepository.findByStatusAndExpiresAtLessThanEqual(OfferStatus.PENDING, now);
        if (expired.isEmpty()) {
            return 0;
        }
        for (DispatchOffer offer : expired) {
            offer.setStatus(OfferStatus.EXPIRED);
            offer.setRespondedAt(now);
            offerRepository.save(offer);
            dispatchQueueWorker.enqueueAfterCommit(offer.getOrderId());
        }
        return expired.size();
    }

    @Scheduled(fixedDelay = 3000)
    @Transactional(readOnly = true)
    public int retryUnassignedReadyOrders() {
        Instant now = Instant.now();
        List<Order> unassigned = orderRepository.findByStatusAndRiderIdIsNull(OrderStatus.READY);
        int enqueued = 0;
        for (Order order : unassigned) {
            if (!offerRepository.existsByOrderIdAndStatusAndExpiresAtAfter(order.getId(), OfferStatus.PENDING, now)) {
                dispatchQueueWorker.enqueue(order.getId());
                enqueued++;
            }
        }
        return enqueued;
    }

    @EventListener
    @Transactional
    public void onOrderStatusChanged(OrderStatusChangedEvent event) {
        if (event.riderId() == null) {
            return;
        }
        if (event.toStatus() == OrderStatus.DELIVERED || event.toStatus() == OrderStatus.CANCELLED) {
            riderRepository.findByIdForUpdate(event.riderId()).ifPresent(rider -> {
                if (rider.getActiveOrderCount() > 0) {
                    rider.setActiveOrderCount(rider.getActiveOrderCount() - 1);
                    riderRepository.save(rider);
                }
            });
        }
    }

    private CandidateSelection findAndLockBestAvailableRider(
            Order targetOrder,
            Set<UUID> excludedRiders,
            double startRadiusKm,
            Instant now
    ) {
        double maxRadiusKm = appProperties.getDispatch().getMaxRadiusKm();
        Restaurant targetRestaurant = targetOrder.getRestaurant();
        double pickupLat = targetRestaurant.getLatitude();
        double pickupLng = targetRestaurant.getLongitude();
        double radius = startRadiusKm;

        while (radius <= maxRadiusKm + 0.001) {
            // Do not truncate before filtering by capacity so full nearby riders never hide farther free ones
            List<NearbyRider> candidates = locationService.findNearestRiders(
                    pickupLat, pickupLng, radius, Integer.MAX_VALUE, excludedRiders
            );

            List<CandidateSelection> eligible = new ArrayList<>();
            for (NearbyRider candidate : candidates) {
                Rider rider = riderRepository.findById(candidate.riderId()).orElse(null);
                if (!hasEffectiveCapacity(rider, now)) {
                    continue;
                }
                eligible.add(scoreCandidate(rider, candidate, targetOrder));
            }
            eligible.sort(Comparator.comparingDouble(CandidateSelection::effectiveDistanceKm));

            // Lock candidate rider row (maintaining strict Order -> Rider lock order) and re-check capacity
            for (CandidateSelection selection : eligible) {
                Rider locked = riderRepository.findByIdForUpdate(selection.rider().riderId()).orElse(null);
                if (hasEffectiveCapacity(locked, now)) {
                    return scoreCandidate(locked, selection.rider(), targetOrder);
                }
            }

            if (radius >= maxRadiusKm) {
                break;
            }
            radius = Math.min(maxRadiusKm, radius * 2.0);
        }
        return null;
    }

    private boolean hasEffectiveCapacity(Rider rider, Instant now) {
        if (rider == null || !rider.hasCapacity()) {
            return false;
        }
        long pendingOffers = offerRepository.countByRiderIdAndStatusAndExpiresAtAfter(
                rider.getId(), OfferStatus.PENDING, now
        );
        return (rider.getActiveOrderCount() + pendingOffers) < rider.getCapacity();
    }

    private CandidateSelection scoreCandidate(Rider rider, NearbyRider candidate, Order targetOrder) {
        UUID batchOrderId = null;
        double effectiveScore = candidate.distanceKm();

        // Bonus: route-compatible batching when rider is carrying an active order with spare capacity
        if (rider.getActiveOrderCount() > 0) {
            batchOrderId = findCompatibleBatchOrderId(rider.getId(), targetOrder);
            if (batchOrderId != null) {
                effectiveScore = Math.max(0.0, candidate.distanceKm() - BATCH_DISTANCE_BONUS_KM);
            }
        }

        return new CandidateSelection(candidate, batchOrderId != null, batchOrderId, effectiveScore);
    }

    private UUID findCompatibleBatchOrderId(UUID riderId, Order newOrder) {
        List<Order> activeOrders = orderRepository.findByRiderIdAndStatusIn(riderId, ACTIVE_BATCHABLE_STATUSES);
        Restaurant newPickup = newOrder.getRestaurant();
        for (Order existing : activeOrders) {
            Restaurant existingPickup = existing.getRestaurant();
            double pickupGapKm = GeoUtils.haversineKm(
                    existingPickup.getLatitude(), existingPickup.getLongitude(),
                    newPickup.getLatitude(), newPickup.getLongitude()
            );
            double dropoffGapKm = GeoUtils.haversineKm(
                    existing.getDeliveryLatitude(), existing.getDeliveryLongitude(),
                    newOrder.getDeliveryLatitude(), newOrder.getDeliveryLongitude()
            );
            if (pickupGapKm <= BATCH_PICKUP_MAX_KM && dropoffGapKm <= BATCH_DROPOFF_MAX_KM) {
                return existing.getId();
            }
        }
        return null;
    }

    private record CandidateSelection(
            NearbyRider rider,
            boolean batched,
            UUID batchedWithOrderId,
            double effectiveDistanceKm
    ) {
    }
}
