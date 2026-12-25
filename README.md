# Tomato Live (OrderPulse)

Backend for **Tomato Live**: order dispatch, high-frequency rider location ingestion, live SSE tracking with dynamic ETA, signed payment webhooks, and grounded AI support.

## Architecture

- **Auth & Users** (`com.OrderPulse.Auth`, `com.OrderPulse.User`): Role-based JWT auth (`CUSTOMER`, `RESTAURANT`, `RIDER`, `ADMIN`), HS256 access tokens, SHA-256 hashed refresh tokens with rotation & reuse detection, JTI revocation on logout, BCrypt passwords, and uniform `ApiErrorResponse` errors.
- **Restaurants & Menus** (`com.OrderPulse.Restaurant`): Pickup coordinates, average prep times, open/closed/paused status, and `BigDecimal`-priced menu items.
- **Orders** (`com.OrderPulse.Order`): Strict state machine (`PLACED → ACCEPTED → READY → PICKED_UP → DELIVERED` + cancellation rules), unique `(customer_id, idempotency_key)` idempotency, payment gating on `ACCEPTED`, immutable status history, and domain events (`OrderReadyEvent`, `OrderStatusChangedEvent`).
- **Location Store** (`com.OrderPulse.Location`): In-memory spatial-grid geo index (`~1.1 km` cells) supporting O(1) concurrent writes for 5-second rider pings, Haversine nearest-rider radius search, and a scheduled 60-second offline sweep persisted to Postgres.
- **Async Dispatch Engine** (`com.OrderPulse.Dispatch`): `OrderReadyEvent` (`AFTER_COMMIT`) enqueues order IDs into a `LinkedBlockingQueue` drained by background worker threads (never inside the HTTP request). Offers expire after 30 seconds and re-enqueue automatically to try the next nearest rider; a scheduled retry sweep re-enqueues any unassigned `READY` orders left behind during temporary rider shortages.
- **Bonus Features (All 3 Implemented)**:
  - **Route Batching:** Riders carrying 1 active order with spare capacity receive a scoring bonus for a 2nd order with pickup within `1.5 km` and dropoff within `2.5 km`, tracked via `batched` and `batchedWithOrderId`.
  - **Surge-Aware Assignment** (`GET /api/dispatch/surge`): Dynamically raises `surgeMultiplier` (`1.0x–2.5x`) based on `waitingReadyOrders / max(1, onlineRiders)`, expanding the initial search radius and tightening offer timeout under high load.
  - **Rate Limiting** (`com.OrderPulse.Common.RateLimitFilter`): Configurable per-client fixed-window limiter returning `429 RATE_LIMITED`, with a dedicated tighter limit (`AI_RATE_LIMIT_PER_MINUTE`) for AI endpoints.
- **Realtime Tracking & ETA** (`com.OrderPulse.Tracking`): `GET /api/orders/:id/track` (SSE) pushes immediate snapshots plus live `status` and `location` events with recalculated ETA.
- **Payments** (`com.OrderPulse.Payment`): `POST /api/payments/webhook` verifies `X-Signature: t=<unix>,v1=<hex HMAC-SHA256(secret, "<t>.<raw>")>` in constant time, rejects stale timestamps (replay protection), and processes events idempotently via unique `provider_event_id`.
- **AI Delivery Intelligence** (`com.OrderPulse.Ai`, Spring AI `2.0.0`):
  - **Customer Delivery Assistant** (`POST /api/support/ask`, `GET /api/support/history`): Uses Spring AI `ChatClient` with `@Tool` calling (`getOrderDetails`, `getRestaurantStatus`, `getRiderLocation`, `getOrderETA`, `getDispatchStatus`, `getPaymentStatus`) strictly authorized via `ToolContext`, with prompt-injection delimiters, timeouts, controlled retries, and grounded fallback when AI is disabled or unavailable.
  - **Async Delay Classification** (`DelayAnalysisService`): Runs asynchronously on `aiExecutor` (`AFTER_COMMIT`), never blocking order creation or dispatch workers. Classifies into `RESTAURANT_DELAY`, `RIDER_UNAVAILABLE`, `POSSIBLE_TRAFFIC`, `LOCATION_STALE`, `HIGH_DEMAND`, `DISPATCH_DELAY`, or `UNKNOWN`, deduplicates by `(order_id, event_reference)`, and stores results in `delay_analyses` with verified facts separated from model estimates.
  - **Admin Operations Intelligence** (`POST /api/admin/ai/ask`, `GET /api/admin/ai/delays`, `GET /api/admin/ai/insights`, `POST /api/admin/ai/analyze/{orderId}`): Strictly `ADMIN`-only, powered by aggregated backend metrics and controlled tools (no arbitrary SQL).
- **Bonus Rate Limiting** (`com.OrderPulse.Common.RateLimitFilter`): Configurable per-client fixed-window limiter returning `429 RATE_LIMITED`, with a dedicated tighter limit (`AI_RATE_LIMIT_PER_MINUTE`) for AI endpoints.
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
| `POST /api/riders/:id/offers/:offerId/accept` | Atomically accept dispatch offer (supports batching) |
| `GET /api/dispatch/surge` | Live surge multiplier and effective dispatch settings |
| `POST /api/payments/webhook` | Signed payment webhook (`whsec_aiopen_r2_test`) |
| `POST /api/support/ask` | Grounded Spring AI customer delivery assistant (tool calling) |
| `GET /api/support/history` | Authenticated customer's support history |
| `POST /api/admin/ai/ask` | ADMIN operations intelligence Q&A |
| `GET /api/admin/ai/delays` | ADMIN paginated delay classifications |
| `GET /api/admin/ai/insights` | ADMIN aggregated operational metrics |
| `POST /api/admin/ai/analyze/{orderId}` | ADMIN trigger idempotent delay classification |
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
AI_RATE_LIMIT_PER_MINUTE=60

# Optional Spring AI / Google Gemini settings (never commit real API keys)
AI_ENABLED=false
GEMINI_API_KEY=
AI_MODEL=gemini-2.5-flash
AI_TEMPERATURE=0.1
AI_TIMEOUT_SECONDS=15
AI_MAX_RETRIES=1
```

## Database Migration for AI Tables

Development uses `spring.jpa.hibernate.ddl-auto=update`. For explicit PostgreSQL migrations in production, run:

```sql
-- See src/main/resources/db/migration/V1__create_ai_tables.sql
```

## AI Safety, Grounding & Fallback

- **Authorization inside tools:** Every `@Tool` method verifies the JWT-derived `AuthenticatedUser` and `authorizedOrderId` from Spring AI `ToolContext`. Prompt injection cannot trick the model into reading another customer's order or calling admin tools.
- **No hallucinations:** Customer questions are wrapped in `<customer_question>` delimiters, tools never run arbitrary SQL, and missing rider locations or ETAs are explicitly reported as unavailable.
- **Non-blocking & resilient:** Delay analysis runs asynchronously on `aiExecutor` after DB commit — never inside HTTP order creation, dispatch workers, or 5-second location pings. If `AI_ENABLED=false` or the provider times out/fails, endpoints fall back gracefully to verified live tool data (`LIVE_ORDER_DATA` / `LIVE_ORDER_DATA_FALLBACK`).

### Example AI Responses

`POST /api/support/ask`:
```json
{
  "orderId": "e9c2...",
  "answer": "Order e9c2... from Tomato Kitchen is currently READY. No delivery rider has been assigned yet. Estimated ETA: 12 minutes. Delay reason: RIDER_UNAVAILABLE (finding an available rider).",
  "orderStatus": "READY",
  "status": "READY",
  "eta": 12,
  "etaMinutes": 12,
  "delayReason": "RIDER_UNAVAILABLE",
  "source": "LIVE_ORDER_DATA",
  "grounded": true,
  "toolCalls": [...]
}
```

`POST /api/admin/ai/analyze/{orderId}`:
```json
{
  "orderId": "e9c2...",
  "eventReference": "MANUAL",
  "orderStatus": "READY",
  "delayDetected": true,
  "reason": "RESTAURANT_DELAY",
  "confidence": 0.98,
  "explanation": "Restaurant preparation took 25 min, exceeding the expected 10 min.",
  "recommendedAction": "Notify restaurant operations to verify kitchen throughput",
  "analysisSource": "VERIFIED_RULES",
  "verifiedFacts": "status=READY, actualPrepMin=25, expectedPrepMin=10, ..."
}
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
