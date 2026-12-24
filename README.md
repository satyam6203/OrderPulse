# Tomato Live (OrderPulse)

Backend for **Tomato Live**: order dispatch, high-frequency rider location ingestion, live SSE tracking with dynamic ETA, signed payment webhooks, and grounded AI support.

## Architecture

- **Auth & Users** (`com.OrderPulse.Auth`, `com.OrderPulse.User`): Role-based JWT auth (`CUSTOMER`, `RESTAURANT`, `RIDER`, `ADMIN`), HS256 access tokens, SHA-256 hashed refresh tokens with rotation & reuse detection, JTI revocation on logout, BCrypt passwords, and uniform `ApiErrorResponse` errors.
- **Restaurants & Menus** (`com.OrderPulse.Restaurant`): Pickup coordinates, average prep times, open/closed/paused status, and `BigDecimal`-priced menu items.
- **Orders** (`com.OrderPulse.Order`): Strict state machine (`PLACED → ACCEPTED → READY → PICKED_UP → DELIVERED` + cancellation rules), unique `(customer_id, idempotency_key)` idempotency, payment gating on `ACCEPTED`, immutable status history, and domain events (`OrderReadyEvent`, `OrderStatusChangedEvent`).
- **Location Store** (`com.OrderPulse.Location`): In-memory spatial-grid geo index (`~1.1 km` cells) supporting O(1) concurrent writes for 5-second rider pings, Haversine nearest-rider radius search, and a scheduled 60-second offline sweep persisted to Postgres.
- **Async Dispatch Engine** (`com.OrderPulse.Dispatch`): `OrderReadyEvent` (`AFTER_COMMIT`) enqueues order IDs into a `LinkedBlockingQueue` drained by background worker threads (never inside the HTTP request). Offers expire after 30 seconds and re-enqueue automatically to try the next nearest rider.
- **Realtime Tracking & ETA** (`com.OrderPulse.Tracking`): `GET /api/orders/:id/track` (SSE) pushes immediate snapshots plus live `status` and `location` events with recalculated ETA.
- **Payments** (`com.OrderPulse.Payment`): `POST /api/payments/webhook` verifies `X-Signature: t=<unix>,v1=<hex HMAC-SHA256(secret, "<t>.<raw>")>` in constant time, rejects stale timestamps (replay protection), and processes events idempotently via unique `provider_event_id`.
- **AI Support** (`com.OrderPulse.Support`): `POST /api/support/ask` answers strictly via tool calls (`lookup_order`, `get_rider_location`, `get_order_history`, `estimate_eta`, `classify_delay`) so it never invents an order status.
- **Bonus Rate Limiting** (`com.OrderPulse.Common.RateLimitFilter`): Configurable per-client fixed-window limiter returning `429 RATE_LIMITED`.
- **OpenAPI Docs**: Interactive Swagger UI at `/docs` and OpenAPI 3.0.3 JSON at `/v3/api-docs`.

## Required Endpoints & Eval Hooks

| Method & Path | Purpose |
| --- | --- |
| `POST /api/eval/actors` | Seed riders, restaurants, and customers (requires `EVAL_ENABLED=true`) |
| `POST /api/auth/register` / `login` / `refresh` / `logout` / `change-password` | JWT auth lifecycle |
| `GET /api/auth/me` | Current user profile |
| `POST /api/orders` | Create order (requires `Idempotency-Key` header; returns `201` or `200` on replay) |
| `GET /api/orders/:id` | Get order JSON (includes `id`, `status`, `total`) |
| `POST /api/orders/:id/status` | Transition order state |
| `GET /api/orders/:id/track` | Subscribe to live SSE updates (`snapshot`, `status`, `location`) |
| `POST /api/riders/:id/location` | Ingest rider location ping |
| `GET /api/riders/:id/offers` | Returns `{"offers": [{"offer_id", "order_id"}]}` |
| `POST /api/riders/:id/offers/:offerId/accept` | Atomically accept dispatch offer |
| `POST /api/payments/webhook` | Signed payment webhook (`whsec_aiopen_r2_test`) |
| `POST /api/support/ask` | Grounded order Q&A and delay classification |
| `GET /docs` | Swagger UI OpenAPI documentation |

## Environment Variables

Copy `.env.example` to `.env` for local runs (`.env` is gitignored):

```properties
DATABASE_URL=jdbc:postgresql://<host>/<db>?sslmode=require&channel_binding=require
DATABASE_USERNAME=<username>
DATABASE_PASSWORD=<password>
JWT_SECRET=<at-least-32-byte-secret>
PAYMENT_WEBHOOK_SECRET=whsec_aiopen_r2_test
EVAL_ENABLED=true
RIDER_OFFLINE_AFTER_SECONDS=60
DISPATCH_OFFER_TIMEOUT_SECONDS=30
RATE_LIMIT_ENABLED=true
RATE_LIMIT_PER_MINUTE=600
```

## Walkthrough Notes

- **How double assignment and over-capacity are prevented:** `DispatchService.acceptOffer` runs inside a database transaction acquiring `PESSIMISTIC_WRITE` row locks in a strict deterministic order (`Order` → `Rider` → `DispatchOffer`). Before assigning, it verifies `offer.status == PENDING`, `expiresAt > now`, `order.status == READY && order.riderId == null`, and `rider.activeOrderCount < rider.capacity`. Upon success, it atomically assigns the order, increments `activeOrderCount`, and supersedes all other pending offers for that order.
- **What happens when a rider accepts after the 30s timeout:** Both the accept path and the scheduled 2-second sweeper reject expired offers. `acceptOffer` marks the offer `EXPIRED` (with `noRollbackFor = OfferConflictException.class` so the status change commits), re-enqueues the order for the next nearest available rider, and returns `409 OFFER_EXPIRED`.
- **How location writes scale:** Pings update an in-memory `ConcurrentHashMap` and a spatial grid bucket (`~1.1 km` cells) in O(1) without scanning all riders on lookup. A scheduled sweep evicts riders silent for > 60 seconds and marks them `OFFLINE` in Postgres.

## Running Locally & Testing

```bash
# Run all unit and integration tests (uses H2 in-memory DB)
./mvnw test

# Run the backend locally (reads .env automatically)
./mvnw spring-boot:run

# Run the load simulator (200 orders, 100 moving riders)
python scripts/simulate.py --base-url http://localhost:8080 --orders 200 --riders 100
```
