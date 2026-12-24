package com.TomatoLive.Rider.Controller;

import com.TomatoLive.Auth.DTO.AuthenticatedUser;
import com.TomatoLive.Dispatch.DTO.AcceptOfferResponse;
import com.TomatoLive.Dispatch.DTO.RiderOffersResponse;
import com.TomatoLive.Dispatch.Service.DispatchService;
import com.TomatoLive.Location.DTO.RiderLocationRequest;
import com.TomatoLive.Location.Models.RiderLocation;
import com.TomatoLive.Location.Service.LocationService;
import com.TomatoLive.Rider.DTO.RiderResponse;
import com.TomatoLive.Rider.Exception.RiderAccessDeniedException;
import com.TomatoLive.Rider.Exception.RiderNotFoundException;
import com.TomatoLive.Rider.Repository.RiderRepository;
import com.TomatoLive.User.Enums.Role;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/riders")
@RequiredArgsConstructor
public class RiderController {

    private final RiderRepository riderRepository;
    private final LocationService locationService;
    private final DispatchService dispatchService;

    @GetMapping("/{riderId}")
    public ResponseEntity<RiderResponse> getRider(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable UUID riderId
    ) {
        if (!actor.userId().equals(riderId) && actor.role() != Role.ADMIN) {
            throw new RiderAccessDeniedException("You can only view your own rider profile");
        }
        return ResponseEntity.ok(
                riderRepository.findById(riderId)
                        .map(RiderResponse::from)
                        .orElseThrow(() -> new RiderNotFoundException(riderId))
        );
    }

    @PostMapping("/{riderId}/location")
    public ResponseEntity<RiderLocation> updateLocation(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable UUID riderId,
            @Valid @RequestBody RiderLocationRequest request
    ) {
        if (!actor.userId().equals(riderId) && actor.role() != Role.ADMIN) {
            throw new RiderAccessDeniedException("You can only update your own rider location");
        }
        RiderLocation saved = locationService.recordLocation(riderId, request.latitude(), request.longitude());
        return ResponseEntity.ok(saved);
    }

    @GetMapping("/{riderId}/offers")
    public ResponseEntity<RiderOffersResponse> getOffers(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable UUID riderId
    ) {
        return ResponseEntity.ok(dispatchService.getActiveOffersForRider(actor, riderId));
    }

    @PostMapping("/{riderId}/offers/{offerId}/accept")
    public ResponseEntity<AcceptOfferResponse> acceptOffer(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable UUID riderId,
            @PathVariable UUID offerId
    ) {
        return ResponseEntity.ok(dispatchService.acceptOffer(actor, riderId, offerId));
    }
}
