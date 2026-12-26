package com.OrderPulse.Ai.Service;

import com.OrderPulse.Common.Config.AppProperties;
import com.OrderPulse.Ai.DTO.DelayAnalysisRequest;
import com.OrderPulse.Ai.DTO.DelayAnalysisResponse;
import com.OrderPulse.Ai.Entity.DelayAnalysis;
import com.OrderPulse.Ai.Entity.DelayReason;
import com.OrderPulse.Ai.Repository.DelayAnalysisRepository;
import com.OrderPulse.Dispatch.Enums.OfferStatus;
import com.OrderPulse.Dispatch.Models.DispatchOffer;
import com.OrderPulse.Dispatch.Repository.DispatchOfferRepository;
import com.OrderPulse.Location.Models.RiderLocation;
import com.OrderPulse.Location.Service.LocationService;
import com.OrderPulse.Order.Enums.OrderStatus;
import com.OrderPulse.Order.Events.OrderStatusChangedEvent;
import com.OrderPulse.Order.Exception.OrderNotFoundException;
import com.OrderPulse.Order.Models.Order;
import com.OrderPulse.Order.Repository.OrderRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

@Service
@Slf4j
@RequiredArgsConstructor
public class DelayAnalysisService {

    private static final int DEFAULT_EXPECTED_DELIVERY_MINUTES = 25;
    private static final int HIGH_DEMAND_WAITING_THRESHOLD = 10;

    private final DelayAnalysisRepository delayAnalysisRepository;
    private final OrderRepository orderRepository;
    private final DispatchOfferRepository offerRepository;
    private final LocationService locationService;
    private final AppProperties appProperties;
    private final ObjectProvider<ChatClient> chatClientProvider;
    private final ObjectMapper objectMapper;

    @Async("aiExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onOrderStatusChanged(OrderStatusChangedEvent event) {
        if (event.toStatus() == OrderStatus.PLACED || event.toStatus() == OrderStatus.CANCELLED) {
            return;
        }
        String eventRef = event.toStatus().name() + ":" + event.changedAt().toEpochMilli();
        try {
            analyzeOrder(event.orderId(), eventRef);
        } catch (Exception ex) {
            log.warn("Async delay analysis failed for order {} ({}): {}", event.orderId(), eventRef, ex.getMessage());
        }
    }

    @Transactional
    public DelayAnalysisResponse analyzeOrder(UUID orderId, String eventReference) {
        String ref = (eventReference == null || eventReference.isBlank()) ? "MANUAL" : eventReference.trim();

        Optional<DelayAnalysis> existing = delayAnalysisRepository.findByOrderIdAndEventReference(orderId, ref);
        if (existing.isPresent()) {
            return DelayAnalysisResponse.from(existing.get());
        }

        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new OrderNotFoundException(orderId));

        Instant now = Instant.now();
        DelayAnalysisRequest input = buildAnalysisInput(order, now);
        Classification classification = classify(input);

        String verifiedFacts = formatVerifiedFacts(input);
        DelayAnalysis entity = DelayAnalysis.builder()
                .orderId(order.getId())
                .restaurantId(order.getRestaurant().getId())
                .eventReference(ref)
                .orderStatus(order.getStatus().name())
                .delayDetected(classification.delayDetected())
                .reason(classification.reason())
                .confidence(classification.confidence())
                .explanation(truncate(classification.explanation(), 1000))
                .recommendedAction(truncate(classification.recommendedAction(), 500))
                .analysisSource(classification.source())
                .verifiedFacts(truncate(verifiedFacts, 1000))
                .analyzedAt(now)
                .build();

        try {
            return DelayAnalysisResponse.from(delayAnalysisRepository.saveAndFlush(entity));
        } catch (DataIntegrityViolationException ex) {
            return delayAnalysisRepository.findByOrderIdAndEventReference(orderId, ref)
                    .map(DelayAnalysisResponse::from)
                    .orElseThrow(() -> ex);
        }
    }

    @Transactional(readOnly = true)
    public Page<DelayAnalysisResponse> listDelays(DelayReason reason, boolean onlyDelayed, Pageable pageable) {
        Page<DelayAnalysis> page;
        if (reason != null) {
            page = delayAnalysisRepository.findByReasonOrderByAnalyzedAtDesc(reason, pageable);
        } else if (onlyDelayed) {
            page = delayAnalysisRepository.findByDelayDetectedTrueOrderByAnalyzedAtDesc(pageable);
        } else {
            page = delayAnalysisRepository.findAll(pageable);
        }
        return page.map(DelayAnalysisResponse::from);
    }

    public Classification classify(DelayAnalysisRequest input) {
        if (appProperties.getAi().isLiveEnabled()) {
            ChatClient chatClient = chatClientProvider.getIfAvailable();
            if (chatClient != null) {
                Classification aiResult = tryClassifyWithSpringAi(chatClient, input);
                if (aiResult != null) {
                    return aiResult;
                }
            }
        }
        return classifyDeterministically(input);
    }

    private Classification tryClassifyWithSpringAi(ChatClient chatClient, DelayAnalysisRequest input) {
        String systemPrompt = """
                You are a delivery delay analyst for Tomato Live.
                Respond ONLY with a valid JSON object matching:
                {"delayDetected": boolean, "reason": "RESTAURANT_DELAY|RIDER_UNAVAILABLE|POSSIBLE_TRAFFIC|LOCATION_STALE|HIGH_DEMAND|DISPATCH_DELAY|UNKNOWN", "confidence": number between 0 and 1, "explanation": string, "recommendedAction": string}
                Rules:
                - Use ONLY the provided verified metrics. Never invent facts.
                - Use UNKNOWN when evidence is insufficient.
                - Never instruct automatic order mutations.
                """;
        String userPrompt = "Verified order metrics: " + safeJson(input);

        int attempts = Math.max(0, appProperties.getAi().getMaxRetries()) + 1;
        for (int attempt = 1; attempt <= attempts; attempt++) {
            try {
                String raw = CompletableFuture.supplyAsync(() ->
                                chatClient.prompt()
                                        .system(systemPrompt)
                                        .user(userPrompt)
                                        .call()
                                        .content())
                        .get(appProperties.getAi().getTimeoutSeconds(), TimeUnit.SECONDS);

                return parseAiClassification(raw);
            } catch (Exception ex) {
                log.warn("Spring AI delay classification attempt {}/{} failed for order {}: {}",
                        attempt, attempts, input.orderId(), ex.getMessage());
            }
        }
        return null;
    }

    private Classification parseAiClassification(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String cleaned = raw.trim();
        if (cleaned.startsWith("```")) {
            int firstBrace = cleaned.indexOf('{');
            int lastBrace = cleaned.lastIndexOf('}');
            if (firstBrace >= 0 && lastBrace > firstBrace) {
                cleaned = cleaned.substring(firstBrace, lastBrace + 1);
            }
        }
        try {
            JsonNode node = objectMapper.readTree(cleaned);
            boolean detected = node.path("delayDetected").asBoolean(false);
            String reasonStr = node.path("reason").asString("UNKNOWN").trim().toUpperCase(Locale.ROOT);
            DelayReason reason;
            try {
                reason = DelayReason.valueOf(reasonStr);
            } catch (IllegalArgumentException ex) {
                reason = DelayReason.UNKNOWN;
            }
            double confidence = Math.max(0.0, Math.min(1.0, node.path("confidence").asDouble(0.5)));
            String explanation = node.path("explanation").asString("Model analysis completed based on available facts.");
            String action = node.path("recommendedAction").asString("Monitor order progress.");
            return new Classification(detected, reason, confidence, explanation, action, "AI_MODEL_ESTIMATE");
        } catch (RuntimeException ex) {
            return null;
        }
    }

    public Classification classifyDeterministically(DelayAnalysisRequest input) {
        Long actualPrep = input.restaurantPreparationMinutes();
        Integer expectedPrep = input.expectedPreparationMinutes();

        if (actualPrep != null && expectedPrep != null && actualPrep > expectedPrep) {
            double confidence = Math.min(0.98, 0.78 + ((actualPrep - expectedPrep) * 0.02));
            return new Classification(
                    true,
                    DelayReason.RESTAURANT_DELAY,
                    round2(confidence),
                    "Restaurant preparation took " + actualPrep + " min, exceeding the expected " + expectedPrep + " min.",
                    "Notify restaurant operations to verify kitchen throughput",
                    "VERIFIED_RULES"
            );
        }

        if (input.riderAssigned() && !input.locationUpdated()) {
            return new Classification(
                    true,
                    DelayReason.LOCATION_STALE,
                    0.86,
                    "A rider is assigned, but no recent GPS location update is available.",
                    "Prompt rider app for location refresh and monitor connectivity",
                    "VERIFIED_RULES"
            );
        }

        if ("READY".equals(input.orderStatus()) && !input.riderAssigned()) {
            if (input.activeWaitingOrders() >= HIGH_DEMAND_WAITING_THRESHOLD) {
                return new Classification(
                        true,
                        DelayReason.HIGH_DEMAND,
                        0.82,
                        input.activeWaitingOrders() + " ready orders are currently waiting for riders.",
                        "Alert city ops to review rider availability and surge incentives",
                        "VERIFIED_RULES"
                );
            }
            if (input.pendingOfferCount() > 0 && input.elapsedMinutesSinceReady() >= 1) {
                return new Classification(
                        true,
                        DelayReason.DISPATCH_DELAY,
                        0.80,
                        "Order is ready and dispatch offers have been sent, awaiting rider acceptance.",
                        "Monitor offer timeout cycle and expand search radius if needed",
                        "VERIFIED_RULES"
                );
            }
            if (input.elapsedMinutesSinceReady() >= 2) {
                return new Classification(
                        true,
                        DelayReason.RIDER_UNAVAILABLE,
                        0.84,
                        "Order has been ready for " + input.elapsedMinutesSinceReady() + " min with no rider assigned.",
                        "Alert ops to check nearby online rider capacity",
                        "VERIFIED_RULES"
                );
            }
        }

        if ("PICKED_UP".equals(input.orderStatus()) && input.elapsedMinutesSincePickup() > input.expectedDeliveryMinutes()) {
            return new Classification(
                    true,
                    DelayReason.POSSIBLE_TRAFFIC,
                    0.72,
                    "Delivery transit (" + input.elapsedMinutesSincePickup() + " min) exceeded expected " + input.expectedDeliveryMinutes() + " min.",
                    "Share updated ETA with customer and monitor rider movement",
                    "VERIFIED_RULES"
            );
        }

        if (actualPrep == null && expectedPrep == null) {
            return new Classification(
                    false,
                    DelayReason.UNKNOWN,
                    0.35,
                    "Insufficient lifecycle evidence to classify a delivery delay.",
                    "Collect more order timing events before escalating",
                    "VERIFIED_RULES"
            );
        }

        return new Classification(
                false,
                DelayReason.UNKNOWN,
                0.40,
                "No verifiable delay threshold has been exceeded based on current order facts.",
                "Continue normal monitoring",
                "VERIFIED_RULES"
        );
    }

    private DelayAnalysisRequest buildAnalysisInput(Order order, Instant now) {
        Long prepMinutes = null;
        if (order.getAcceptedAt() != null) {
            Instant end = order.getReadyAt() != null ? order.getReadyAt() : now;
            prepMinutes = Math.max(0, Duration.between(order.getAcceptedAt(), end).toMinutes());
        }

        boolean riderAssigned = order.getRiderId() != null;
        boolean locationUpdated = false;
        if (riderAssigned) {
            Optional<RiderLocation> loc = locationService.getLocation(order.getRiderId());
            locationUpdated = loc.isPresent() && locationService.isOnline(order.getRiderId(), now);
        }

        List<DispatchOffer> offers = offerRepository.findByOrderId(order.getId());
        long pendingOffers = offers.stream().filter(o -> o.getStatus() == OfferStatus.PENDING).count();
        long elapsedReady = order.getReadyAt() != null
                ? Math.max(0, Duration.between(order.getReadyAt(), now).toMinutes()) : 0;
        long elapsedPickup = order.getPickedUpAt() != null
                ? Math.max(0, Duration.between(order.getPickedUpAt(), now).toMinutes()) : 0;

        int waitingCount = (int) orderRepository.findByStatus(OrderStatus.READY, org.springframework.data.domain.Pageable.unpaged())
                .stream()
                .filter(o -> o.getRiderId() == null)
                .count();

        return new DelayAnalysisRequest(
                order.getId(),
                order.getStatus().name(),
                order.getStatus().name(),
                prepMinutes,
                order.getRestaurant().getAvgPrepTimeMinutes(),
                riderAssigned,
                locationUpdated,
                pendingOffers,
                elapsedReady,
                elapsedPickup,
                DEFAULT_EXPECTED_DELIVERY_MINUTES,
                waitingCount
        );
    }

    private String formatVerifiedFacts(DelayAnalysisRequest input) {
        return "status=" + input.orderStatus()
                + ", actualPrepMin=" + input.restaurantPreparationMinutes()
                + ", expectedPrepMin=" + input.expectedPreparationMinutes()
                + ", riderAssigned=" + input.riderAssigned()
                + ", locationOnline=" + input.locationUpdated()
                + ", pendingOffers=" + input.pendingOfferCount()
                + ", readyElapsedMin=" + input.elapsedMinutesSinceReady()
                + ", pickupElapsedMin=" + input.elapsedMinutesSincePickup();
    }

    private String safeJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (RuntimeException ex) {
            return String.valueOf(obj);
        }
    }

    private double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private String truncate(String value, int maxLen) {
        if (value == null || value.length() <= maxLen) {
            return value;
        }
        return value.substring(0, maxLen);
    }

    public record Classification(
            boolean delayDetected,
            DelayReason reason,
            double confidence,
            String explanation,
            String recommendedAction,
            String source
    ) {
    }
}
