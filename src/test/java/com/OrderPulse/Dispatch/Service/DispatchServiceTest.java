package com.OrderPulse.Dispatch.Service;

import com.OrderPulse.Auth.DTO.AuthenticatedUser;
import com.OrderPulse.Common.Config.AppProperties;
import com.OrderPulse.Dispatch.DTO.AcceptOfferResponse;
import com.OrderPulse.Dispatch.DTO.SurgeStatusResponse;
import com.OrderPulse.Dispatch.Enums.OfferStatus;
import com.OrderPulse.Dispatch.Exception.OfferConflictException;
import com.OrderPulse.Dispatch.Models.DispatchOffer;
import com.OrderPulse.Dispatch.Repository.DispatchOfferRepository;
import com.OrderPulse.Location.Models.NearbyRider;
import com.OrderPulse.Location.Service.LocationService;
import com.OrderPulse.Order.Enums.OrderStatus;
import com.OrderPulse.Order.Models.Order;
import com.OrderPulse.Order.Repository.OrderRepository;
import com.OrderPulse.Restaurant.Models.Restaurant;
import com.OrderPulse.Rider.Enums.RiderStatus;
import com.OrderPulse.Rider.Models.Rider;
import com.OrderPulse.Rider.Repository.RiderRepository;
import com.OrderPulse.User.Enums.Role;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DispatchServiceTest {

    @Mock private DispatchOfferRepository offerRepository;
    @Mock private OrderRepository orderRepository;
    @Mock private RiderRepository riderRepository;
    @Mock private LocationService locationService;
    @Mock private DispatchQueueWorker dispatchQueueWorker;
    @Mock private ApplicationEventPublisher eventPublisher;
    @Mock private EntityManager entityManager;

    private AppProperties appProperties;
    private DispatchService dispatchService;

    @BeforeEach
    void setUp() {
        appProperties = new AppProperties();
        appProperties.getDispatch().setOfferTimeoutSeconds(30);
        appProperties.getDispatch().setInitialRadiusKm(5.0);
        appProperties.getDispatch().setMaxRadiusKm(25.0);
        dispatchService = new DispatchService(
                offerRepository, orderRepository, riderRepository,
                locationService, dispatchQueueWorker, eventPublisher, appProperties
        );
        dispatchService.setEntityManager(entityManager);
    }

    @Test
    void surgeNeverShortensOfferTimeout() {
        when(orderRepository.countByStatusAndRiderIdIsNull(OrderStatus.READY)).thenReturn(100L);
        when(locationService.getActiveIndexedCount()).thenReturn(2);

        SurgeStatusResponse surge = dispatchService.computeSurgeStatus();

        assertThat(surge.surgeActive()).isTrue();
        assertThat(surge.surgeMultiplier()).isGreaterThan(1.25);
        assertThat(surge.effectiveOfferTimeoutSeconds()).isEqualTo(30L);
    }

    @Test
    void findsRiderBeyondNearest25WhenNearest25AreFullUsingBatchedQueriesAndFreshLock() {
        UUID orderId = UUID.randomUUID();
        Restaurant rest = Restaurant.builder().latitude(12.97).longitude(77.59).build();
        Order order = Order.builder().id(orderId).status(OrderStatus.READY).restaurant(rest)
                .deliveryLatitude(12.98).deliveryLongitude(77.60).build();

        List<NearbyRider> nearby = new ArrayList<>();
        List<Rider> allRiders = new ArrayList<>();
        for (int i = 0; i < 25; i++) {
            UUID fullId = UUID.randomUUID();
            nearby.add(new NearbyRider(fullId, 12.97, 77.59, 0.1 + i * 0.01));
            allRiders.add(Rider.builder().id(fullId).capacity(1).activeOrderCount(1).status(RiderStatus.ONLINE).build());
        }
        UUID freeId = UUID.randomUUID();
        nearby.add(new NearbyRider(freeId, 12.975, 77.595, 1.5));
        Rider freeCached = Rider.builder().id(freeId).capacity(2).activeOrderCount(0).status(RiderStatus.ONLINE).build();
        Rider freeFresh = Rider.builder().id(freeId).capacity(2).activeOrderCount(0).status(RiderStatus.ONLINE).build();
        allRiders.add(freeCached);

        when(orderRepository.findByIdForUpdate(orderId)).thenReturn(Optional.of(order));
        when(offerRepository.existsByOrderIdAndStatusAndExpiresAtAfter(eq(orderId), eq(OfferStatus.PENDING), any())).thenReturn(false);
        when(offerRepository.findByOrderId(orderId)).thenReturn(List.of());
        when(locationService.findNearestRiders(eq(12.97), eq(77.59), anyDouble(), eq(Integer.MAX_VALUE), any()))
                .thenReturn(nearby);
        when(riderRepository.findAllById(any())).thenReturn(allRiders);
        when(offerRepository.countPendingOffersByRiderIds(any(), any())).thenReturn(List.of());
        when(riderRepository.findByIdForUpdate(freeId)).thenReturn(Optional.of(freeFresh));
        when(offerRepository.countByRiderIdAndStatusAndExpiresAtAfter(eq(freeId), eq(OfferStatus.PENDING), any())).thenReturn(0L);
        when(offerRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Optional<DispatchOffer> offered = dispatchService.dispatchOrder(orderId);

        assertThat(offered).isPresent();
        assertThat(offered.get().getRiderId()).isEqualTo(freeId);
        // Verify single batched reads, zero per-rider findById, and detach-before-lock freshness
        verify(riderRepository, never()).findById(any());
        verify(riderRepository, times(1)).findAllById(any());
        verify(offerRepository, times(1)).countPendingOffersByRiderIds(any(), any());
        InOrder inOrder = inOrder(entityManager, riderRepository);
        inOrder.verify(entityManager).detach(freeCached);
        inOrder.verify(riderRepository).findByIdForUpdate(freeId);
    }

    @Test
    void unexpiredPendingOffersCountAgainstCapacity() {
        UUID orderId = UUID.randomUUID();
        UUID riderId = UUID.randomUUID();
        Restaurant rest = Restaurant.builder().latitude(12.97).longitude(77.59).build();
        Order order = Order.builder().id(orderId).status(OrderStatus.READY).restaurant(rest)
                .deliveryLatitude(12.98).deliveryLongitude(77.60).build();
        Rider rider = Rider.builder().id(riderId).capacity(1).activeOrderCount(0).status(RiderStatus.ONLINE).build();

        when(orderRepository.findByIdForUpdate(orderId)).thenReturn(Optional.of(order));
        when(offerRepository.existsByOrderIdAndStatusAndExpiresAtAfter(eq(orderId), eq(OfferStatus.PENDING), any())).thenReturn(false);
        when(offerRepository.findByOrderId(orderId)).thenReturn(List.of());
        when(locationService.findNearestRiders(eq(12.97), eq(77.59), anyDouble(), eq(Integer.MAX_VALUE), any()))
                .thenReturn(List.of(new NearbyRider(riderId, 12.97, 77.59, 0.2)));
        when(riderRepository.findAllById(any())).thenReturn(List.of(rider));
        when(offerRepository.countPendingOffersByRiderIds(any(), any()))
                .thenReturn(List.<Object[]>of(new Object[]{riderId, 1L}));

        assertThat(dispatchService.dispatchOrder(orderId)).isEmpty();
        verify(offerRepository, never()).save(any());
    }

    @Test
    void startsNewRoundWhenAllEligibleRidersExpiredAndKeepsRejectedEligible() {
        UUID orderId = UUID.randomUUID();
        UUID riderA = UUID.randomUUID();
        Restaurant rest = Restaurant.builder().latitude(12.97).longitude(77.59).build();
        Order order = Order.builder().id(orderId).status(OrderStatus.READY).restaurant(rest)
                .deliveryLatitude(12.98).deliveryLongitude(77.60).build();
        Rider rA = Rider.builder().id(riderA).capacity(2).activeOrderCount(0).status(RiderStatus.ONLINE).build();

        DispatchOffer expired = DispatchOffer.builder().orderId(orderId).riderId(riderA).status(OfferStatus.EXPIRED).build();
        when(orderRepository.findByIdForUpdate(orderId)).thenReturn(Optional.of(order));
        when(offerRepository.existsByOrderIdAndStatusAndExpiresAtAfter(eq(orderId), eq(OfferStatus.PENDING), any())).thenReturn(false);
        when(offerRepository.findByOrderId(orderId)).thenReturn(List.of(expired));
        when(locationService.findNearestRiders(eq(12.97), eq(77.59), anyDouble(), eq(Integer.MAX_VALUE), eq(java.util.Set.of())))
                .thenReturn(List.of(new NearbyRider(riderA, 12.97, 77.59, 0.2)));
        when(riderRepository.findAllById(any())).thenReturn(List.of(rA));
        when(offerRepository.countPendingOffersByRiderIds(any(), any())).thenReturn(List.of());
        when(riderRepository.findByIdForUpdate(riderA)).thenReturn(Optional.of(rA));
        when(offerRepository.countByRiderIdAndStatusAndExpiresAtAfter(eq(riderA), eq(OfferStatus.PENDING), any())).thenReturn(0L);
        when(offerRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Optional<DispatchOffer> offer = dispatchService.dispatchOrder(orderId);
        assertThat(offer).isPresent();
        assertThat(offer.get().getRiderId()).isEqualTo(riderA);
    }

    @Test
    void widensSearchRadiusToFindUntriedRiderBeforeReofferingExpiredRider() {
        UUID orderId = UUID.randomUUID();
        UUID nearExpired = UUID.randomUUID();
        UUID farUntried = UUID.randomUUID();
        Restaurant rest = Restaurant.builder().latitude(12.97).longitude(77.59).build();
        Order order = Order.builder().id(orderId).status(OrderStatus.READY).restaurant(rest)
                .deliveryLatitude(12.98).deliveryLongitude(77.60).build();
        Rider rNear = Rider.builder().id(nearExpired).capacity(2).activeOrderCount(0).status(RiderStatus.ONLINE).build();
        Rider rFar = Rider.builder().id(farUntried).capacity(2).activeOrderCount(0).status(RiderStatus.ONLINE).build();

        DispatchOffer expired = DispatchOffer.builder().orderId(orderId).riderId(nearExpired).status(OfferStatus.EXPIRED).build();
        when(orderRepository.findByIdForUpdate(orderId)).thenReturn(Optional.of(order));
        when(offerRepository.existsByOrderIdAndStatusAndExpiresAtAfter(eq(orderId), eq(OfferStatus.PENDING), any())).thenReturn(false);
        when(offerRepository.findByOrderId(orderId)).thenReturn(List.of(expired));
        // Initial 5 km scan sees only the previously EXPIRED rider
        when(locationService.findNearestRiders(eq(12.97), eq(77.59), eq(5.0), eq(Integer.MAX_VALUE), any()))
                .thenReturn(List.of(new NearbyRider(nearExpired, 12.9701, 77.5901, 0.5)));
        // Expanded 10 km scan discovers the untried rider
        when(locationService.findNearestRiders(eq(12.97), eq(77.59), eq(10.0), eq(Integer.MAX_VALUE), any()))
                .thenReturn(List.of(
                        new NearbyRider(nearExpired, 12.9701, 77.5901, 0.5),
                        new NearbyRider(farUntried, 12.99, 77.65, 8.0)
                ));
        when(riderRepository.findAllById(eq(List.of(nearExpired)))).thenReturn(List.of(rNear));
        when(riderRepository.findAllById(eq(List.of(nearExpired, farUntried)))).thenReturn(List.of(rNear, rFar));
        when(offerRepository.countPendingOffersByRiderIds(any(), any())).thenReturn(List.of());
        when(riderRepository.findByIdForUpdate(farUntried)).thenReturn(Optional.of(rFar));
        when(offerRepository.countByRiderIdAndStatusAndExpiresAtAfter(eq(farUntried), eq(OfferStatus.PENDING), any())).thenReturn(0L);
        when(offerRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Optional<DispatchOffer> offer = dispatchService.dispatchOrder(orderId);

        assertThat(offer).isPresent();
        assertThat(offer.get().getRiderId()).isEqualTo(farUntried);
    }

    @Test
    void rotatesFairlyAcrossTwoNonRespondingRidersInABABOrder() {
        UUID orderId = UUID.randomUUID();
        UUID riderA = UUID.randomUUID();
        UUID riderB = UUID.randomUUID();
        Restaurant rest = Restaurant.builder().latitude(12.97).longitude(77.59).build();
        Order order = Order.builder().id(orderId).status(OrderStatus.READY).restaurant(rest)
                .deliveryLatitude(12.98).deliveryLongitude(77.60).build();
        Rider rA = Rider.builder().id(riderA).capacity(2).activeOrderCount(0).status(RiderStatus.ONLINE).build();
        Rider rB = Rider.builder().id(riderB).capacity(2).activeOrderCount(0).status(RiderStatus.ONLINE).build();

        List<DispatchOffer> history = new ArrayList<>();
        List<UUID> offeredOrder = new ArrayList<>();

        when(orderRepository.findByIdForUpdate(orderId)).thenReturn(Optional.of(order));
        when(offerRepository.existsByOrderIdAndStatusAndExpiresAtAfter(eq(orderId), eq(OfferStatus.PENDING), any())).thenReturn(false);
        when(offerRepository.findByOrderId(orderId)).thenAnswer(inv -> new ArrayList<>(history));
        when(locationService.findNearestRiders(eq(12.97), eq(77.59), anyDouble(), eq(Integer.MAX_VALUE), any()))
                .thenReturn(List.of(
                        new NearbyRider(riderA, 12.9701, 77.5901, 0.2),
                        new NearbyRider(riderB, 12.9705, 77.5905, 0.5)
                ));
        when(riderRepository.findAllById(any())).thenReturn(List.of(rA, rB));
        when(offerRepository.countPendingOffersByRiderIds(any(), any())).thenReturn(List.of());
        when(riderRepository.findByIdForUpdate(riderA)).thenReturn(Optional.of(rA));
        when(riderRepository.findByIdForUpdate(riderB)).thenReturn(Optional.of(rB));
        when(offerRepository.countByRiderIdAndStatusAndExpiresAtAfter(any(), eq(OfferStatus.PENDING), any())).thenReturn(0L);
        when(offerRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        for (int round = 0; round < 4; round++) {
            DispatchOffer offer = dispatchService.dispatchOrder(orderId).orElseThrow();
            offeredOrder.add(offer.getRiderId());
            offer.setStatus(OfferStatus.EXPIRED);
            history.add(offer);
        }

        assertThat(offeredOrder).containsExactly(riderA, riderB, riderA, riderB);
    }

    @Test
    void repeatAcceptBySameRiderIsIdempotentWithoutDoubleCountingCapacity() {
        UUID orderId = UUID.randomUUID();
        UUID riderId = UUID.randomUUID();
        UUID offerId = UUID.randomUUID();
        Instant now = Instant.now();

        AuthenticatedUser actor = new AuthenticatedUser(riderId, Role.RIDER, "jti", now.plusSeconds(300));
        Order order = Order.builder().id(orderId).status(OrderStatus.READY).riderId(riderId).build();
        Rider rider = Rider.builder().id(riderId).capacity(2).activeOrderCount(1).status(RiderStatus.ONLINE).build();
        DispatchOffer accepted = DispatchOffer.builder().id(offerId).orderId(orderId).riderId(riderId)
                .status(OfferStatus.ACCEPTED).respondedAt(now).expiresAt(now.plusSeconds(20)).build();

        when(offerRepository.findById(offerId)).thenReturn(Optional.of(accepted));
        when(orderRepository.findByIdForUpdate(orderId)).thenReturn(Optional.of(order));
        when(riderRepository.findByIdForUpdate(riderId)).thenReturn(Optional.of(rider));
        when(offerRepository.findByIdForUpdate(offerId)).thenReturn(Optional.of(accepted));

        AcceptOfferResponse resp = dispatchService.acceptOffer(actor, riderId, offerId);

        assertThat(resp.offerStatus()).isEqualTo(OfferStatus.ACCEPTED);
        assertThat(rider.getActiveOrderCount()).isEqualTo(1);
        verify(riderRepository, never()).save(any());
    }

    @Test
    void expiredOfferAcceptReturns409AndEnqueuesAfterCommit() {
        UUID orderId = UUID.randomUUID();
        UUID riderId = UUID.randomUUID();
        UUID offerId = UUID.randomUUID();
        Instant now = Instant.now();

        AuthenticatedUser actor = new AuthenticatedUser(riderId, Role.RIDER, "jti", now.plusSeconds(300));
        Order order = Order.builder().id(orderId).status(OrderStatus.READY).build();
        Rider rider = Rider.builder().id(riderId).capacity(2).activeOrderCount(0).status(RiderStatus.ONLINE).build();
        DispatchOffer expiredOffer = DispatchOffer.builder().id(offerId).orderId(orderId).riderId(riderId)
                .status(OfferStatus.PENDING).expiresAt(now.minusSeconds(2)).build();

        when(offerRepository.findById(offerId)).thenReturn(Optional.of(expiredOffer));
        when(orderRepository.findByIdForUpdate(orderId)).thenReturn(Optional.of(order));
        when(riderRepository.findByIdForUpdate(riderId)).thenReturn(Optional.of(rider));
        when(offerRepository.findByIdForUpdate(offerId)).thenReturn(Optional.of(expiredOffer));

        assertThatThrownBy(() -> dispatchService.acceptOffer(actor, riderId, offerId))
                .isInstanceOf(OfferConflictException.class);
        assertThat(expiredOffer.getStatus()).isEqualTo(OfferStatus.EXPIRED);
        verify(dispatchQueueWorker).enqueueAfterCommit(orderId);
    }

    @Test
    void dispatchQueueDeduplicatesOrderIds() {
        DispatchQueueWorker worker = new DispatchQueueWorker(dispatchService);
        UUID orderId = UUID.randomUUID();
        assertThat(worker.enqueue(orderId)).isTrue();
        assertThat(worker.enqueue(orderId)).isFalse();
        assertThat(worker.getQueueSize()).isEqualTo(1);
    }
}
