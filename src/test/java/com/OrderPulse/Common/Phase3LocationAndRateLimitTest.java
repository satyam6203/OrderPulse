package com.OrderPulse.Common;

import com.OrderPulse.Common.Config.AppProperties;
import com.OrderPulse.Location.Service.InMemoryLocationStore;
import com.OrderPulse.Location.Service.LocationService;
import com.OrderPulse.Rider.Enums.RiderStatus;
import com.OrderPulse.Rider.Repository.RiderRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class Phase3LocationAndRateLimitTest {

    @Mock private RiderRepository riderRepository;
    @Mock private ApplicationEventPublisher eventPublisher;
    @Mock private TransactionTemplate transactionTemplate;
    @Mock private TransactionStatus txStatus;

    @Test
    void repeatLocationPingsDoNotWriteToPostgresEveryPing() {
        AppProperties props = new AppProperties();
        InMemoryLocationStore store = new InMemoryLocationStore(60);
        LocationService service = new LocationService(store, riderRepository, eventPublisher, props, transactionTemplate);

        UUID riderId = UUID.randomUUID();
        doAnswer(inv -> {
            Consumer<TransactionStatus> action = inv.getArgument(0);
            action.accept(txStatus);
            return null;
        }).when(transactionTemplate).executeWithoutResult(any());
        when(riderRepository.updateLocationWithoutVersion(eq(riderId), anyDouble(), anyDouble(), any(), eq(RiderStatus.ONLINE)))
                .thenReturn(1);

        service.recordLocation(riderId, 12.97, 77.59);
        service.recordLocation(riderId, 12.971, 77.591);
        service.recordLocation(riderId, 12.972, 77.592);

        verify(riderRepository, times(1))
                .updateLocationWithoutVersion(eq(riderId), anyDouble(), anyDouble(), any(), eq(RiderStatus.ONLINE));
        assertThat(store.get(riderId)).isPresent();
        assertThat(store.get(riderId).get().latitude()).isEqualTo(12.972);
    }

    @Test
    void inMemoryLocationStoreEvictsStaleRiders() {
        InMemoryLocationStore store = new InMemoryLocationStore(60);
        UUID stale = UUID.randomUUID();
        UUID fresh = UUID.randomUUID();
        Instant now = Instant.now();

        store.put(stale, 12.97, 77.59, now.minusSeconds(90));
        store.put(fresh, 12.97, 77.59, now);

        assertThat(store.findNearest(12.97, 77.59, 5.0, 10, Set.of(), now.minusSeconds(60)))
                .extracting("riderId")
                .containsExactly(fresh);
        assertThat(store.evictStale(now.minusSeconds(60))).isEqualTo(1);
        assertThat(store.activeCount()).isEqualTo(1);
    }

    @Test
    void rateLimitExemptsAuthenticatedRiderPingsAndIgnoresUntrustedForwardedFor() throws Exception {
        AppProperties props = new AppProperties();
        props.getRateLimit().setEnabled(true);
        props.getRateLimit().setRequestsPerMinute(2);
        props.getRateLimit().setTrustProxy(false);

        RateLimitFilter filter = new RateLimitFilter(new ObjectMapper(), props);

        // 10 authenticated rider pings from same IP must never be throttled
        for (int i = 0; i < 10; i++) {
            MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/riders/" + UUID.randomUUID() + "/location");
            req.addHeader("Authorization", "Bearer test-token");
            req.setRemoteAddr("10.0.0.1");
            MockHttpServletResponse resp = new MockHttpServletResponse();
            filter.doFilter(req, resp, new MockFilterChain());
            assertThat(resp.getStatus()).isEqualTo(200);
        }

        // Spoofed X-Forwarded-For must be ignored when trustProxy=false (unauthenticated request stays limited)
        for (int i = 0; i < 3; i++) {
            MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/auth/login");
            req.setRemoteAddr("10.0.0.2");
            req.addHeader("X-Forwarded-For", "1.2.3." + i);
            MockHttpServletResponse resp = new MockHttpServletResponse();
            filter.doFilter(req, resp, new MockFilterChain());
            if (i < 2) {
                assertThat(resp.getStatus()).isEqualTo(200);
            } else {
                assertThat(resp.getStatus()).isEqualTo(429);
            }
        }
    }

    @Test
    void allows1000AuthenticatedOrderRequestsPlusWebhookAndEvalWhileLimitingAuthAndAi() throws Exception {
        AppProperties props = new AppProperties();
        props.getRateLimit().setEnabled(true);
        props.getRateLimit().setRequestsPerMinute(5);
        props.getRateLimit().setAiRequestsPerMinute(2);
        props.getRateLimit().setTrustProxy(false);

        RateLimitFilter filter = new RateLimitFilter(new ObjectMapper(), props);

        for (int i = 0; i < 1000; i++) {
            MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/orders");
            req.addHeader("Authorization", "Bearer order-token");
            req.setRemoteAddr("10.0.1.1");
            MockHttpServletResponse resp = new MockHttpServletResponse();
            filter.doFilter(req, resp, new MockFilterChain());
            assertThat(resp.getStatus()).isEqualTo(200);
        }

        // Order subpaths, webhook, and eval actors are exempt
        for (String exemptPath : new String[]{"/api/orders/123", "/api/payments/webhook", "/api/eval/actors"}) {
            for (int i = 0; i < 10; i++) {
                MockHttpServletRequest req = new MockHttpServletRequest("POST", exemptPath);
                if (exemptPath.startsWith("/api/orders/")) {
                    req.addHeader("Authorization", "Bearer order-token");
                }
                req.setRemoteAddr("10.0.1.1");
                MockHttpServletResponse resp = new MockHttpServletResponse();
                filter.doFilter(req, resp, new MockFilterChain());
                assertThat(resp.getStatus()).isEqualTo(200);
            }
        }

        // Register remains limited (5/min)
        for (int i = 0; i < 6; i++) {
            MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/auth/register");
            req.setRemoteAddr("10.0.1.2");
            MockHttpServletResponse resp = new MockHttpServletResponse();
            filter.doFilter(req, resp, new MockFilterChain());
            assertThat(resp.getStatus()).isEqualTo(i < 5 ? 200 : 429);
        }

        // AI support remains limited (2/min)
        for (int i = 0; i < 3; i++) {
            MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/support/ask");
            req.addHeader("Authorization", "Bearer cust-token");
            req.setRemoteAddr("10.0.1.3");
            MockHttpServletResponse resp = new MockHttpServletResponse();
            filter.doFilter(req, resp, new MockFilterChain());
            assertThat(resp.getStatus()).isEqualTo(i < 2 ? 200 : 429);
        }
    }
}
