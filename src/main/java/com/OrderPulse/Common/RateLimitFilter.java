package com.OrderPulse.Common;

import com.OrderPulse.Common.Config.AppProperties;
import com.OrderPulse.User.Exception.ApiErrorResponse;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

/**
 * Fixed-window per-client rate limiter (configurable via RATE_LIMIT_ENABLED).
 * Exempts authenticated rider location/offer endpoints so fleets behind one IP
 * are never throttled, and only trusts X-Forwarded-For when trustProxy=true.
 */
@Component
@Order(1)
public class RateLimitFilter extends OncePerRequestFilter {

    private static final long WINDOW_MS = 60_000L;
    private static final Pattern RIDER_FLEET_PATH =
            Pattern.compile("^/api/riders/[^/]+/(location|offers(/.*)?)$");

    private final ObjectMapper objectMapper;
    private final boolean enabled;
    private final int maxRequestsPerMinute;
    private final int aiMaxRequestsPerMinute;
    private final boolean trustProxy;
    private final ConcurrentHashMap<String, WindowCounter> counters = new ConcurrentHashMap<>();

    public RateLimitFilter(
            ObjectMapper objectMapper,
            AppProperties appProperties
    ) {
        this.objectMapper = objectMapper;
        this.enabled = appProperties.getRateLimit().isEnabled();
        this.maxRequestsPerMinute = appProperties.getRateLimit().getRequestsPerMinute();
        this.aiMaxRequestsPerMinute = appProperties.getRateLimit().getAiRequestsPerMinute();
        this.trustProxy = appProperties.getRateLimit().isTrustProxy();
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if (!enabled) {
            return true;
        }
        String path = request.getRequestURI();
        if (path.equals("/health")
                || path.startsWith("/docs")
                || path.startsWith("/v3/api-docs")
                || path.equals("/api/payments/webhook")
                || path.equals("/api/eval/actors")) {
            return true;
        }
        String auth = request.getHeader(HttpHeaders.AUTHORIZATION);
        boolean hasBearer = auth != null && auth.startsWith("Bearer ");
        if (!hasBearer) {
            return false;
        }
        return RIDER_FLEET_PATH.matcher(path).matches()
                || path.equals("/api/orders")
                || path.startsWith("/api/orders/");
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String path = request.getRequestURI();
        boolean isAiEndpoint = path.equals("/api/support/ask") || path.startsWith("/api/admin/ai/");
        int limit = isAiEndpoint ? aiMaxRequestsPerMinute : maxRequestsPerMinute;
        String bucket = isAiEndpoint ? "ai:" : "api:";
        String key = bucket + resolveClientKey(request);
        long now = System.currentTimeMillis();

        WindowCounter counter = counters.compute(key, (k, existing) -> {
            if (existing == null || now - existing.windowStartMs >= WINDOW_MS) {
                return new WindowCounter(now);
            }
            return existing;
        });

        int count = counter.count.incrementAndGet();
        response.setHeader("X-RateLimit-Limit", String.valueOf(limit));
        response.setHeader("X-RateLimit-Remaining", String.valueOf(Math.max(0, limit - count)));

        if (count > limit) {
            ApiErrorResponse body = new ApiErrorResponse(
                    Instant.now(),
                    HttpStatus.TOO_MANY_REQUESTS.value(),
                    HttpStatus.TOO_MANY_REQUESTS.getReasonPhrase(),
                    "RATE_LIMITED",
                    "Too many requests. Please slow down.",
                    request.getRequestURI(),
                    Map.of()
            );
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            objectMapper.writeValue(response.getOutputStream(), body);
            return;
        }

        filterChain.doFilter(request, response);
    }

    private String resolveClientKey(HttpServletRequest request) {
        if (trustProxy) {
            String forwarded = request.getHeader("X-Forwarded-For");
            if (forwarded != null && !forwarded.isBlank()) {
                int comma = forwarded.indexOf(',');
                return (comma >= 0 ? forwarded.substring(0, comma) : forwarded).trim();
            }
        }
        return request.getRemoteAddr();
    }

    private static final class WindowCounter {
        final long windowStartMs;
        final AtomicInteger count = new AtomicInteger(0);

        WindowCounter(long windowStartMs) {
            this.windowStartMs = windowStartMs;
        }
    }
}
