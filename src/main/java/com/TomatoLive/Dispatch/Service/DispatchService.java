package com.TomatoLive.Dispatch.Service;

import com.TomatoLive.Auth.DTO.AuthenticatedUser;
import com.TomatoLive.Dispatch.DTO.AcceptOfferResponse;
import com.TomatoLive.Dispatch.DTO.OfferSummary;
import com.TomatoLive.Dispatch.DTO.RiderOffersResponse;
import com.TomatoLive.Dispatch.Enums.OfferStatus;
import com.TomatoLive.Dispatch.Exception.OfferConflictException;
import com.TomatoLive.Dispatch.Exception.OfferNotFoundException;
import com.TomatoLive.Dispatch.Models.DispatchOffer;
import com.TomatoLive.Dispatch.Repository.DispatchOfferRepository;
import com.TomatoLive.Location.Models.NearbyRider;
import com.TomatoLive.Location.Service.LocationService;
import com.TomatoLive.Order.Enums.OrderStatus;
import com.TomatoLive.Order.Events.OrderStatusChangedEvent;
import com.TomatoLive.Order.Exception.OrderNotFoundException;
import com.TomatoLive.Order.Models.Order;
import com.TomatoLive.Order.Repository.OrderRepository;
import com.TomatoLive.Restaurant.Models.Restaurant;
import com.TomatoLive.Rider.Exception.RiderAccessDeniedException;
import com.TomatoLive.Rider.Exception.RiderNotFoundException;
import com.TomatoLive.Rider.Models.Rider;
import com.TomatoLive.Rider.Repository.RiderRepository;
import com.TomatoLive.User.Enums.Role;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
@Slf4j
@RequiredArgsConstructor
public class DispatchService {

    private final DispatchOfferRepository offerRepository;
    private final OrderRepository orderRepository;
    private final RiderRepository riderRepository;
    private final LocationService locationService;
    private final DispatchQueueWorker dispatchQueueWorker;
    private final ApplicationEventPublisher eventPublisher;

    @Value("${app.dispatch.offer-timeout-seconds:30}")
    private long offerTimeoutSeconds = 30;

    @Value("${app.dispatch.initial-radius-km:5.0}")
    private double initialRadiusKm = 5.0;

    @Value("${app.dispatch.max-radius-km:25.0}")
    private double maxRadiusKm = 25.0;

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

        Set<UUID> excludedRiders = new HashSet<>();
        for (DispatchOffer prev : offerRepository.findByOrderId(orderId)) {
            excludedRiders.add(prev.getRiderId());
        }

        Restaurant restaurant = order.getRestaurant();
        double pickupLat = restaurant.getLatitude();
        double pickupLng = restaurant.getLongitude();

        NearbyRider chosen = findBestAvailableRider(pickupLat, pickupLng, excludedRiders);
        if (chosen == null) {
            log.debug("No available rider currently found for order {}", orderId);
            return Optional.empty();
        }

        DispatchOffer offer = DispatchOffer.builder()
                .orderId(orderId)
                .riderId(chosen.riderId())
                .status(OfferStatus.PENDING)
                .distanceKm(chosen.distanceKm())
                .offeredAt(now)
                .expiresAt(now.plusSeconds(offerTimeoutSeconds))
                .build();

        DispatchOffer saved = offerRepository.save(offer);
        log.info("Offered order {} to rider {} ({} km away, expires at {})",
                orderId, chosen.riderId(), String.format("%.2f", chosen.distanceKm()), saved.getExpiresAt());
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

        if (offer.getStatus() != OfferStatus.PENDING) {
            throw new OfferConflictException("OFFER_NOT_ACTIVE",
                    "Offer is no longer pending (current status: " + offer.getStatus() + ")");
        }

        if (!offer.getExpiresAt().isAfter(now)) {
            offer.setStatus(OfferStatus.EXPIRED);
            offer.setRespondedAt(now);
            offerRepository.save(offer);
            dispatchQueueWorker.enqueue(orderId);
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
            dispatchQueueWorker.enqueue(orderId);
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

        return new AcceptOfferResponse(offer.getId(), orderId, riderId, offer.getStatus(), now);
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
            dispatchQueueWorker.enqueue(offer.getOrderId());
        }
        return expired.size();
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

    private NearbyRider findBestAvailableRider(double pickupLat, double pickupLng, Set<UUID> excludedRiders) {
        double radius = initialRadiusKm;
        while (radius <= maxRadiusKm + 0.001) {
            List<NearbyRider> candidates = locationService.findNearestRiders(
                    pickupLat, pickupLng, radius, 25, excludedRiders
            );
            for (NearbyRider candidate : candidates) {
                Rider rider = riderRepository.findById(candidate.riderId()).orElse(null);
                if (rider != null && rider.hasCapacity()) {
                    return candidate;
                }
            }
            if (radius >= maxRadiusKm) {
                break;
            }
            radius = Math.min(maxRadiusKm, radius * 2.0);
        }
        return null;
    }
}
