package com.OrderPulse;

import com.OrderPulse.Auth.DTO.AuthenticatedUser;
import com.OrderPulse.Dispatch.Enums.OfferStatus;
import com.OrderPulse.Dispatch.Exception.OfferConflictException;
import com.OrderPulse.Dispatch.Models.DispatchOffer;
import com.OrderPulse.Dispatch.Repository.DispatchOfferRepository;
import com.OrderPulse.Dispatch.Service.DispatchService;
import com.OrderPulse.Location.Service.LocationService;
import com.OrderPulse.Order.DTO.CreateOrderRequest;
import com.OrderPulse.Order.DTO.OrderItemRequest;
import com.OrderPulse.Order.Enums.OrderPaymentStatus;
import com.OrderPulse.Order.Enums.OrderStatus;
import com.OrderPulse.Order.Exception.InvalidOrderRequestException;
import com.OrderPulse.Order.Exception.InvalidOrderTransitionException;
import com.OrderPulse.Order.Models.Order;
import com.OrderPulse.Order.Repository.OrderRepository;
import com.OrderPulse.Order.Service.OrderService;
import com.OrderPulse.Payment.Service.PaymentWebhookService;
import com.OrderPulse.Restaurant.Enums.RestaurantStatus;
import com.OrderPulse.Restaurant.Models.MenuItem;
import com.OrderPulse.Restaurant.Models.Restaurant;
import com.OrderPulse.Restaurant.Repository.MenuItemRepository;
import com.OrderPulse.Restaurant.Repository.RestaurantRepository;
import com.OrderPulse.Rider.Enums.RiderStatus;
import com.OrderPulse.Rider.Models.Rider;
import com.OrderPulse.Rider.Repository.RiderRepository;
import com.OrderPulse.User.Enums.Role;
import com.OrderPulse.User.Models.User;
import com.OrderPulse.User.Service.UserService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Full PostgreSQL integration tests using Testcontainers.
 * Automatically runs in CI (where Docker is available) and skips cleanly when Docker is absent.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@EnabledIf("dockerAvailable")
class OrderPulsePostgresIntegrationTest {

    static boolean dockerAvailable() {
        try {
            Process process = new ProcessBuilder("docker", "info")
                    .redirectErrorStream(true)
                    .start();
            boolean finished = process.waitFor(5, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                return false;
            }
            return process.exitValue() == 0;
        } catch (Exception ex) {
            return false;
        }
    }

    private static final String TEST_WEBHOOK_SECRET = "tc-test-webhook-secret-12345";
    private static final String TEST_JWT_SECRET = "tc-test-jwt-secret-key-at-least-32-bytes-long";

    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @DynamicPropertySource
    static void registerProps(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "update");
        registry.add("app.jwt.secret", () -> TEST_JWT_SECRET);
        registry.add("app.payments.webhook-secret", () -> TEST_WEBHOOK_SECRET);
        registry.add("app.eval.enabled", () -> "true");
        registry.add("app.ai.enabled", () -> "false");
        registry.add("app.location.redis-url", () -> "");
        registry.add("app.rate-limit.enabled", () -> "false");
    }

    @Autowired private UserService userService;
    @Autowired private RestaurantRepository restaurantRepository;
    @Autowired private MenuItemRepository menuItemRepository;
    @Autowired private RiderRepository riderRepository;
    @Autowired private OrderRepository orderRepository;
    @Autowired private OrderService orderService;
    @Autowired private DispatchService dispatchService;
    @Autowired private DispatchOfferRepository offerRepository;
    @Autowired private LocationService locationService;
    @Autowired private PaymentWebhookService webhookService;
    @Autowired private MockMvc mockMvc;

    @Test
    void parallelAcceptsNeverDoubleAssignOrderOrExceedCapacity() throws Exception {
        // Isolated zone near (10, 10)
        Seed seed = seedRestaurantAndCustomer("race", 10.0, 10.0);
        Rider r1 = seedRider("race-r1", 1, 10.0, 10.0);
        Rider r2 = seedRider("race-r2", 1, 10.0, 10.0);
        Order order = seedReadyOrder(seed);

        Instant exp = Instant.now().plusSeconds(30);
        DispatchOffer o1 = offerRepository.save(DispatchOffer.builder()
                .orderId(order.getId()).riderId(r1.getId()).status(OfferStatus.PENDING).expiresAt(exp).build());
        DispatchOffer o2 = offerRepository.save(DispatchOffer.builder()
                .orderId(order.getId()).riderId(r2.getId()).status(OfferStatus.PENDING).expiresAt(exp).build());

        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger successes = new AtomicInteger();
        AtomicInteger conflicts = new AtomicInteger();
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<?> f1 = pool.submit(() -> tryAccept(start, r1.getId(), o1.getId(), successes, conflicts));
            Future<?> f2 = pool.submit(() -> tryAccept(start, r2.getId(), o2.getId(), successes, conflicts));
            start.countDown();
            f1.get();
            f2.get();
        }

        assertThat(successes.get()).isEqualTo(1);
        assertThat(conflicts.get()).isEqualTo(1);
        Order reloaded = orderRepository.findById(order.getId()).orElseThrow();
        assertThat(reloaded.getRiderId()).isIn(r1.getId(), r2.getId());
        assertThat(riderRepository.findById(r1.getId()).orElseThrow().getActiveOrderCount()
                + riderRepository.findById(r2.getId()).orElseThrow().getActiveOrderCount()).isEqualTo(1);
    }

    @Test
    void acceptAfterTimeoutReturnsConflictAndMovesToNextRider() throws Exception {
        // Isolated zone near (20, 20)
        Seed seed = seedRestaurantAndCustomer("timeout", 20.0, 20.0);
        Rider r1 = seedRider("to-r1", 2, 20.0001, 20.0001);
        Rider r2 = seedRider("to-r2", 2, 20.0010, 20.0010);
        Order order = seedReadyOrder(seed);

        DispatchOffer expired = offerRepository.save(DispatchOffer.builder()
                .orderId(order.getId()).riderId(r1.getId()).status(OfferStatus.PENDING)
                .expiresAt(Instant.now().minusSeconds(5)).build());

        AuthenticatedUser actor1 = new AuthenticatedUser(r1.getId(), Role.RIDER, "j1", Instant.now().plusSeconds(60));
        assertThatThrownBy(() -> dispatchService.acceptOffer(actor1, r1.getId(), expired.getId()))
                .isInstanceOf(OfferConflictException.class);
        assertThat(offerRepository.findById(expired.getId()).orElseThrow().getStatus()).isEqualTo(OfferStatus.EXPIRED);

        // Background dispatch-worker may have already picked up the after-commit enqueue!
        Optional<DispatchOffer> nextOffer = Optional.empty();
        for (int i = 0; i < 20; i++) {
            nextOffer = offerRepository.findByOrderId(order.getId()).stream()
                    .filter(o -> o.getStatus() == OfferStatus.PENDING)
                    .findFirst();
            if (nextOffer.isPresent()) {
                break;
            }
            nextOffer = dispatchService.dispatchOrder(order.getId());
            if (nextOffer.isPresent()) {
                break;
            }
            Thread.sleep(100);
        }

        assertThat(nextOffer).isPresent();
        assertThat(nextOffer.get().getRiderId()).isEqualTo(r2.getId());
    }

    @Test
    void dispatchSkipsNearest25FullRidersAndOffersRider26() {
        // Isolated zone near (30, 30) so no rider from other tests interferes
        Seed seed = seedRestaurantAndCustomer("cap26", 30.0, 30.0);
        for (int i = 0; i < 25; i++) {
            seedRider("full-" + i, 1, 30.0 + i * 0.0001, 30.0, 1);
        }
        Rider free = seedRider("free-26", 2, 30.01, 30.01, 0);
        Order order = seedReadyOrder(seed);

        Optional<DispatchOffer> offer = dispatchService.dispatchOrder(order.getId());
        if (offer.isEmpty()) {
            // In case async dispatch worker beat us to it, read the persisted offer
            offer = offerRepository.findByOrderId(order.getId()).stream()
                    .filter(o -> o.getStatus() == OfferStatus.PENDING)
                    .findFirst();
        }
        assertThat(offer).isPresent();
        assertThat(offer.get().getRiderId()).isEqualTo(free.getId());
    }

    @Test
    void concurrentLocationPingsDoNotCollideWithAcceptVersion() throws Exception {
        // Isolated zone near (40, 40)
        Seed seed = seedRestaurantAndCustomer("pingrace", 40.0, 40.0);
        Rider r = seedRider("pr-r1", 2, 40.0, 40.0);
        Order order = seedReadyOrder(seed);
        DispatchOffer offer = offerRepository.save(DispatchOffer.builder()
                .orderId(order.getId()).riderId(r.getId()).status(OfferStatus.PENDING)
                .expiresAt(Instant.now().plusSeconds(30)).build());

        try (ExecutorService pool = Executors.newFixedThreadPool(4)) {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < 10; i++) {
                final int idx = i;
                futures.add(pool.submit(() -> locationService.recordLocation(r.getId(), 40.0 + idx * 0.0005, 40.0)));
            }
            AuthenticatedUser actor = new AuthenticatedUser(r.getId(), Role.RIDER, "jp", Instant.now().plusSeconds(60));
            Future<?> accept = pool.submit(() -> dispatchService.acceptOffer(actor, r.getId(), offer.getId()));
            accept.get();
            for (Future<?> f : futures) {
                f.get();
            }
        }
        locationService.flushPendingLocations();
        assertThat(orderRepository.findById(order.getId()).orElseThrow().getRiderId()).isEqualTo(r.getId());
    }

    @Test
    void illegalTransitionsAndConcurrentIdempotencyKey() throws Exception {
        // Isolated zone near (50, 50)
        Seed seed = seedRestaurantAndCustomer("idem", 50.0, 50.0);
        AuthenticatedUser cust = new AuthenticatedUser(seed.customer().getId(), Role.CUSTOMER, "jc", Instant.now().plusSeconds(60));
        CreateOrderRequest req = new CreateOrderRequest(
                seed.restaurant().getId(),
                List.of(new OrderItemRequest(seed.item().getId(), 1)),
                null, "Addr", 50.01, 50.01, null
        );
        String key = "idem-" + UUID.randomUUID();
        List<UUID> ids = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            CountDownLatch start = new CountDownLatch(1);
            Future<UUID> a = pool.submit(() -> createOrderId(start, cust, key, req));
            Future<UUID> b = pool.submit(() -> createOrderId(start, cust, key, req));
            start.countDown();
            ids.add(a.get());
            ids.add(b.get());
        }
        long distinct = ids.stream().filter(id -> id != null).distinct().count();
        assertThat(distinct).isEqualTo(1);
        UUID orderId = ids.stream().filter(id -> id != null).findFirst().orElseThrow();

        AuthenticatedUser rest = new AuthenticatedUser(seed.owner().getId(), Role.RESTAURANT, "jr", Instant.now().plusSeconds(60));
        assertThatThrownBy(() -> orderService.updateStatus(rest, orderId, OrderStatus.DELIVERED, null))
                .isInstanceOf(InvalidOrderTransitionException.class);
    }

    @Test
    void webhooksRejectForgedExpiredReplayedMissingAndMismatchedAmount() {
        // Isolated zone near (60, 60)
        Seed seed = seedRestaurantAndCustomer("wh", 60.0, 60.0);
        Order order = seedPlacedOrder(seed);
        String okBody = "{\"id\":\"evt_tc_1\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":\""
                + order.getId() + "\",\"amount\":" + order.getTotal() + "}}";
        long now = Instant.now().getEpochSecond();

        assertThatThrownBy(() -> webhookService.verifySignature("t=" + now + ",v1=bad", okBody))
                .isInstanceOf(PaymentWebhookService.InvalidWebhookSignatureException.class);

        long oldTs = now - 600;
        String oldSig = "t=" + oldTs + ",v1=" + PaymentWebhookService.computeHmacHex(TEST_WEBHOOK_SECRET, oldTs + "." + okBody);
        assertThatThrownBy(() -> webhookService.verifySignature(oldSig, okBody))
                .isInstanceOf(PaymentWebhookService.InvalidWebhookSignatureException.class);

        String missingAmt = "{\"id\":\"evt_tc_2\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":\"" + order.getId() + "\"}}";
        assertThatThrownBy(() -> webhookService.processEvent(missingAmt))
                .isInstanceOf(IllegalArgumentException.class);

        String wrongAmt = "{\"id\":\"evt_tc_3\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":\""
                + order.getId() + "\",\"amount\":1.00}}";
        assertThatThrownBy(() -> webhookService.processEvent(wrongAmt))
                .isInstanceOf(InvalidOrderRequestException.class);

        assertThat(webhookService.processEvent(okBody).get("status")).isEqualTo("processed");
        assertThat(webhookService.processEvent(okBody).get("status")).isEqualTo("duplicate");
    }

    @Test
    void normalUserCannotCreateAdminViaRegisterOrUsersEndpoint() throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Attacker\",\"email\":\"atk-" + UUID.randomUUID()
                                + "@test.com\",\"password\":\"Password123!\",\"role\":\"ADMIN\"}"))
                .andExpect(status().isForbidden());

        String regBody = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Normal User\",\"email\":\"norm-" + UUID.randomUUID()
                                + "@test.com\",\"password\":\"Password123!\",\"role\":\"CUSTOMER\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String token = new ObjectMapper().readTree(regBody).get("accessToken").asString();

        mockMvc.perform(post("/api/users")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Fake Admin\",\"email\":\"fake-" + UUID.randomUUID()
                                + "@test.com\",\"password\":\"Password123!\",\"role\":\"ADMIN\"}"))
                .andExpect(status().isForbidden());
    }

    private void tryAccept(CountDownLatch start, UUID riderId, UUID offerId, AtomicInteger ok, AtomicInteger conflict) {
        try {
            start.await();
            AuthenticatedUser actor = new AuthenticatedUser(riderId, Role.RIDER, "j-" + riderId, Instant.now().plusSeconds(60));
            dispatchService.acceptOffer(actor, riderId, offerId);
            ok.incrementAndGet();
        } catch (OfferConflictException ex) {
            conflict.incrementAndGet();
        } catch (Exception ex) {
            throw new RuntimeException(ex);
        }
    }

    private UUID createOrderId(CountDownLatch start, AuthenticatedUser cust, String key, CreateOrderRequest req) {
        try {
            start.await();
            return orderService.createOrder(cust, key, req).order().id();
        } catch (DataIntegrityViolationException ex) {
            return orderService.findExistingByIdempotencyKey(cust.userId(), key).map(r -> r.id()).orElse(null);
        } catch (Exception ex) {
            throw new RuntimeException(ex);
        }
    }

    private Seed seedRestaurantAndCustomer(String prefix, double lat, double lng) {
        String tag = prefix + "-" + UUID.randomUUID().toString().substring(0, 6);
        User owner = userService.createUserEntity("Owner", tag + "-o@test.com", null, "Pass12345!", Role.RESTAURANT, true);
        User customer = userService.createUserEntity("Cust", tag + "-c@test.com", null, "Pass12345!", Role.CUSTOMER, true);
        Restaurant rest = restaurantRepository.save(Restaurant.builder()
                .owner(owner).name("TC Kitchen " + tag).addressLine1("1 Main").city("City")
                .latitude(lat).longitude(lng).status(RestaurantStatus.OPEN).avgPrepTimeMinutes(15).build());
        MenuItem item = menuItemRepository.save(MenuItem.builder()
                .restaurant(rest).name("Item").price(new BigDecimal("199.00")).available(true).build());
        return new Seed(owner, customer, rest, item);
    }

    private Rider seedRider(String tag, int cap, double lat, double lng) {
        return seedRider(tag, cap, lat, lng, 0);
    }

    private Rider seedRider(String tag, int cap, double lat, double lng, int active) {
        User u = userService.createUserEntity("Rider " + tag, tag + "-" + UUID.randomUUID().toString().substring(0, 6) + "@test.com",
                null, "Pass12345!", Role.RIDER, true);
        Rider r = riderRepository.save(Rider.builder()
                .id(u.getId()).capacity(cap).activeOrderCount(active)
                .status(RiderStatus.ONLINE).latitude(lat).longitude(lng).lastLocationAt(Instant.now()).build());
        locationService.indexLocation(r.getId(), lat, lng, Instant.now());
        return r;
    }

    private Order seedPlacedOrder(Seed seed) {
        return orderRepository.save(Order.builder()
                .customer(seed.customer()).restaurant(seed.restaurant())
                .idempotencyKey("k-" + UUID.randomUUID())
                .status(OrderStatus.PLACED).paymentStatus(OrderPaymentStatus.PENDING)
                .subtotal(new BigDecimal("199.00")).total(new BigDecimal("199.00"))
                .deliveryAddress("Addr")
                .deliveryLatitude(seed.restaurant().getLatitude() + 0.01)
                .deliveryLongitude(seed.restaurant().getLongitude() + 0.01)
                .build());
    }

    private Order seedReadyOrder(Seed seed) {
        return orderRepository.save(Order.builder()
                .customer(seed.customer()).restaurant(seed.restaurant())
                .idempotencyKey("k-" + UUID.randomUUID())
                .status(OrderStatus.READY).paymentStatus(OrderPaymentStatus.SUCCEEDED)
                .subtotal(new BigDecimal("199.00")).total(new BigDecimal("199.00"))
                .deliveryAddress("Addr")
                .deliveryLatitude(seed.restaurant().getLatitude() + 0.01)
                .deliveryLongitude(seed.restaurant().getLongitude() + 0.01)
                .build());
    }

    private record Seed(User owner, User customer, Restaurant restaurant, MenuItem item) {
    }
}
