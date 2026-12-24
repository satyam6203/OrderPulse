package com.TomatoLive.Order.Controller;

import com.TomatoLive.Auth.DTO.AuthenticatedUser;
import com.TomatoLive.Order.DTO.CreateOrderRequest;
import com.TomatoLive.Order.DTO.OrderResponse;
import com.TomatoLive.Order.DTO.OrderStatusHistoryResponse;
import com.TomatoLive.Order.DTO.UpdateOrderStatusRequest;
import com.TomatoLive.Order.Enums.OrderStatus;
import com.TomatoLive.Order.Service.OrderService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/orders")
@RequiredArgsConstructor
public class OrderController {

    private final OrderService orderService;

    @PostMapping
    public ResponseEntity<OrderResponse> createOrder(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody CreateOrderRequest request
    ) {
        try {
            OrderService.CreateOrderResult result = orderService.createOrder(actor, idempotencyKey, request);
            if (result.replayed()) {
                return ResponseEntity.ok(result.order());
            }
            URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                    .path("/{id}")
                    .buildAndExpand(result.order().id())
                    .toUri();
            return ResponseEntity.created(location).body(result.order());
        } catch (DataIntegrityViolationException ex) {
            // Concurrent duplicate request with the same Idempotency-Key hit the unique constraint.
            return orderService.findExistingByIdempotencyKey(actor.userId(), idempotencyKey)
                    .map(ResponseEntity::ok)
                    .orElseThrow(() -> ex);
        }
    }

    @GetMapping("/{orderId}")
    public ResponseEntity<OrderResponse> getOrder(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable UUID orderId
    ) {
        return ResponseEntity.ok(orderService.getOrder(actor, orderId));
    }

    @GetMapping
    public ResponseEntity<Page<OrderResponse>> listOrders(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @RequestParam(required = false) OrderStatus status,
            @PageableDefault(size = 20) Pageable pageable
    ) {
        return ResponseEntity.ok(orderService.listOrders(actor, status, pageable));
    }

    @PostMapping("/{orderId}/status")
    public ResponseEntity<OrderResponse> updateStatus(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable UUID orderId,
            @Valid @RequestBody UpdateOrderStatusRequest request
    ) {
        return ResponseEntity.ok(orderService.updateStatus(actor, orderId, request.status(), request.reason()));
    }

    @GetMapping("/{orderId}/history")
    public ResponseEntity<List<OrderStatusHistoryResponse>> getOrderHistory(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable UUID orderId
    ) {
        return ResponseEntity.ok(orderService.getOrderHistory(actor, orderId));
    }
}
