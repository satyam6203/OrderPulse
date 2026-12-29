# OrderPulse Architecture

## Diagram

```mermaid
flowchart LR
  C[Customer / Restaurant / Rider / Admin] -->|REST + JWT| API[Spring Boot API]
  PAY[Mock payment provider] -->|signed webhook| API
  API --> DB[(PostgreSQL)]
  API -->|order READY, after commit| Q[In-process queue]
  Q --> W[Dispatch workers]
  W --> DB
  W --> LOC[(Location store: in-memory or Redis GEO)]
  API -->|rider pings| LOC
  API -->|SSE async lanes| C
  API -->|verified tool data| LLM[Groq LLM, optional]
```

One deployable with separate modules: `Auth`, `User`, `Restaurant`, `Order`, `Payment`, `Dispatch`, `Location`, `Rider`, `Tracking`, `Ai`, `Common`, and `Eval`.

## Data model

```mermaid
erDiagram
  USER ||--o{ USER_ADDRESS : saves
  USER ||--o{ REFRESH_TOKEN : owns
  USER ||--o{ REVOKED_ACCESS_TOKEN : revokes
  USER ||--o{ AUTH_AUDIT_LOG : logs
  USER ||--o| RIDER : "shared UUID"
  USER ||--o{ RESTAURANT : owns
  USER ||--o{ ORDER : places
  RESTAURANT ||--o{ MENU_ITEM : has
  RESTAURANT ||--o{ ORDER : receives
  ORDER ||--|{ ORDER_ITEM : contains
  ORDER ||--o{ ORDER_STATUS_HISTORY : tracks
  ORDER ||--o{ DISPATCH_OFFER : "order_id ref"
  RIDER ||--o{ DISPATCH_OFFER : "rider_id ref"
  RIDER ||--o{ ORDER : "rider_id ref"
  ORDER ||--o{ PAYMENT_EVENT : "order_id ref"
  ORDER ||--o{ DELAY_ANALYSIS : "order_id ref"
  ORDER ||--o{ SUPPORT_CONVERSATION_HISTORY : "order_id ref"
```

`dispatch_offers`, `payment_events`, `delay_analyses`, and `support_conversation_history` store UUID reference columns rather than JPA `@ManyToOne` foreign keys to keep modules decoupled.

## Order states
`PLACED → ACCEPTED → READY → PICKED_UP → DELIVERED`.
- `ACCEPTED` requires `paymentStatus == SUCCEEDED` and is performed by the restaurant owner (or `ADMIN`).
- `READY` is performed by the restaurant owner (or `ADMIN`) and publishes `OrderReadyEvent` (`AFTER_COMMIT`).
- `PICKED_UP` and `DELIVERED` are performed by the assigned rider (or `ADMIN`).
- `CANCELLED`: `CUSTOMER`, `RESTAURANT` owner, or `ADMIN` may cancel `PLACED`/`ACCEPTED`/`READY`; terminal states (`DELIVERED`/`CANCELLED`) and `PICKED_UP` cannot be cancelled. Cancellation supersedes pending dispatch offers and releases the rider's active order count if already assigned.

## No double assignment
- `DispatchService.dispatchOrder` locks the `Order` row, queries riders without truncating before capacity checks (one batched `findAllById` and one grouped `countPendingOffersByRiderIds`), detaches the pre-read `Rider` to force a fresh `SELECT ... FOR UPDATE`, and counts unexpired `PENDING` offers against capacity before creating an offer.
- `acceptOffer` runs in one transaction with deterministic lock order (`Order → Rider → DispatchOffer`), rechecks status, assigned rider, expiry, and capacity, and supersedes all other pending offers. A repeat accept by the same rider on an already-`ACCEPTED` offer returns `200` without counting capacity twice.

## Late accept
Offers expire after 30 seconds (fixed; surge changes search radius only). A late accept marks the offer `EXPIRED`, commits that status change, enqueues the order `AFTER_COMMIT` (deduplicated in `DispatchQueueWorker`), and returns `409`. Re-dispatch widens the search radius up to `maxRadiusKm` (`25 km`) for untried riders first; if none remain, it falls back to riders with the fewest `EXPIRED` offers for that order, then distance.

## Location writes
The `LocationStore` interface uses `RedisGeoLocationStore` (`GEOADD` + 60s TTL last-seen keys) when `REDIS_URL` is set (`rediss://` TLS and URL-encoded passwords supported), or `InMemoryLocationStore` (`ConcurrentHashMap` + ~`1.1 km` grid) otherwise. The first ping for a rider persists to PostgreSQL once without touching `@Version` on existing rows; repeat pings update only the location store and are flushed periodically every 10 seconds via the targeted JPQL query `updateLocationWithoutVersion`. Riders silent for 60 seconds are evicted and marked `OFFLINE`.

## Trade-offs
- The dispatch queue (`LinkedBlockingQueue`, 4 daemon threads) is in-process. Scheduled sweeps recover expired offers (2s) and unassigned `READY` orders (3s) after restarts. An external broker would be needed for multi-instance deployment.
- `InMemoryLocationStore` works for one instance only. Set `REDIS_URL` to share rider locations across instances.
- SSE subscribers are held in memory (8 single-threaded ordered lanes hashed by `orderId`), so live tracking assumes one instance.
- AI support gathers order data through authorized tool methods and passes the verified output into a single-turn Groq prompt. This limits invented answers and avoids Groq's `reasoning_content` replay error in Spring AI `2.0.0`, though the model does not select tools dynamically. Async delay classification runs on `aiExecutor` off the dispatch path.

## Next steps
External message broker, shared pub/sub for SSE, and sustained load testing against a multi-instance deployment.
