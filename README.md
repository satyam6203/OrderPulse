<div align="center">

# OrderPulse

**High-Concurrency Food Order Dispatch, Live Tracking & AI Delivery Intelligence Backend**

[![Java 21](https://img.shields.io/badge/Java-21-ED8B00?style=flat-square&logo=openjdk&logoColor=white)](https://adoptium.net/)
[![Spring Boot 4.2.1](https://img.shields.io/badge/Spring%20Boot-4.2.1-6DB33F?style=flat-square&logo=springboot&logoColor=white)](https://spring.io/projects/spring-boot)
[![Spring AI 2.0.0](https://img.shields.io/badge/Spring%20AI-2.0.0-6DB33F?style=flat-square&logo=spring&logoColor=white)](https://spring.io/projects/spring-ai)
[![PostgreSQL](https://img.shields.io/badge/PostgreSQL-Neon-4169E1?style=flat-square&logo=postgresql&logoColor=white)](https://neon.tech/)
[![Docker](https://img.shields.io/badge/Docker-Temurin%2021-2496ED?style=flat-square&logo=docker&logoColor=white)](./Dockerfile)
[![Azure App Service](https://img.shields.io/badge/Azure-App%20Service-0078D4?style=flat-square&logo=microsoftazure&logoColor=white)](https://orderpulse-btf2e2h2ahe4evdd.eastasia-01.azurewebsites.net/)

[Live API](https://orderpulse-btf2e2h2ahe4evdd.eastasia-01.azurewebsites.net/) ·
[Swagger UI](https://orderpulse-btf2e2h2ahe4evdd.eastasia-01.azurewebsites.net/docs) ·
[OpenAPI Spec](https://orderpulse-btf2e2h2ahe4evdd.eastasia-01.azurewebsites.net/v3/api-docs) ·
[GitHub Repository](https://github.com/satyam6203/OrderPulse)

</div>

---

## Table of Contents

- [Project Overview](#project-overview)
- [Quick Links](#quick-links)
- [Setup](#setup)
- [Test Logins](#test-logins)
- [Feature Status](#feature-status)
- [AI Usage Log](#ai-usage-log)
- [Complete Project File Architecture](#complete-project-file-architecture)
- [System Architecture](#system-architecture)
- [Core Features](#core-features)
- [Technology Stack](#technology-stack)
- [API Documentation](#api-documentation)
- [Database Architecture](#database-architecture)
- [Installation and Local Setup](#installation-and-local-setup)
- [Azure Deployment and CI/CD](#azure-deployment-and-cicd)
- [Testing and Verification](#testing-and-verification)
- [Engineering Highlights](#engineering-highlights)

---

## Project Overview

**OrderPulse** is a Spring Boot backend engineered for real-time city-scale food delivery operations (originally built around the *Tomato Live* backend challenge brief, targeting ~50,000 orders/day in a single city).

It solves seven core backend engineering challenges inside a single, modular deployable:

1. **Real-Time Food Order Management** — Strict lifecycle enforcement (`PLACED → ACCEPTED → READY → PICKED_UP → DELIVERED` with cancellation rules), immutable status auditing, and idempotent order creation.
2. **High-Frequency Rider Location Tracking** — O(1) concurrent in-memory spatial-grid writes for 5-second rider pings, Haversine nearest-rider radius queries, and automatic 60-second offline detection.
3. **Asynchronous Order Dispatch** — Decoupled `AFTER_COMMIT` event publishing into an in-memory `LinkedBlockingQueue` drained by background worker threads, keeping dispatch work out of HTTP request threads.
4. **Automatic Rider Assignment & Reassignment** — Race-safe offer acceptance using deterministic database row locking (`Order → Rider → DispatchOffer`), 30-second offer timeouts, automatic expiry sweeps, and unassigned order retries.
5. **Payment Webhook Verification** — Constant-time HMAC-SHA256 signature validation, timestamp replay protection, idempotent event deduplication, and payment gating before restaurant acceptance.
6. **Live Delivery Tracking & ETA** — Real-time Server-Sent Events (SSE) streaming immediate snapshots, status transitions, rider coordinates, and recalculated ETAs.
7. **AI-Powered Delivery Support & Delay Analysis** — Spring AI (`ChatClient` + Groq via OpenAI-compatible API) customer support via authorized tool calling, async delay root-cause classification, and `ADMIN` operational intelligence with deterministic grounded fallback.

---

## Quick Links

| Resource | URL |
| --- | --- |
| **GitHub Repository** | https://github.com/satyam6203/OrderPulse |
| **Live Deployment (Azure)** | https://orderpulse-btf2e2h2ahe4evdd.eastasia-01.azurewebsites.net/ |
| **Health Check** | https://orderpulse-btf2e2h2ahe4evdd.eastasia-01.azurewebsites.net/health |
| **Swagger UI** | https://orderpulse-btf2e2h2ahe4evdd.eastasia-01.azurewebsites.net/docs |
| **OpenAPI 3.0.3 JSON** | https://orderpulse-btf2e2h2ahe4evdd.eastasia-01.azurewebsites.net/v3/api-docs |

---

## Setup

1. Clone the repository and copy the environment template (`.env` is gitignored):
   ```bash
   git clone https://github.com/satyam6203/OrderPulse.git
   cd OrderPulse
   cp .env.example .env
   ```
2. Fill in `.env` with your PostgreSQL credentials (`DATABASE_URL`, `DATABASE_USERNAME`, `DATABASE_PASSWORD`), a 32+ byte `JWT_SECRET`, and `PAYMENT_WEBHOOK_SECRET`. `.env.example` lists every environment variable read by `src/main/resources/application.properties` with no real secret values.
3. Run tests and start the server:
   ```bash
   ./mvnw test
   ./mvnw spring-boot:run
   ```
   *(On Windows PowerShell, use `.\mvnw.cmd`.)*
4. Open `http://localhost:8080/` (redirects to `/docs` Swagger UI).

---

## Test Logins

All three demo accounts below were registered on the live Azure app via `POST /api/auth/register` (`HTTP 201`) and verified able to sign in via `POST /api/auth/login`:

| Role | Email | Password |
| --- | --- | --- |
| `CUSTOMER` | `demo.customer@orderpulse.test` | `DemoPass123!` |
| `RESTAURANT` | `demo.restaurant@orderpulse.test` | `DemoPass123!` |
| `RIDER` | `demo.rider@orderpulse.test` | `DemoPass123!` |

*(No admin password is published. To create the first `ADMIN`, configure `ADMIN_EMAIL` and `ADMIN_PASSWORD` in environment variables; self-registration as `ADMIN` is blocked with `403`.)*

---

## Feature Status

Strict status based on actual verification evidence:

| Item | Feature | Status | Notes |
| --- | --- | --- | --- |
| **M1** | Auth, roles, validation & uniform errors | done and verified | Register/login/refresh/logout/revocation and `401`/`403`/`400` verified live on Azure |
| **M2** | Order state machine & idempotency | done and verified | Full lifecycle, `Idempotency-Key` replay, payment gating, and illegal transition `409` verified live on Azure |
| **M3** | Rider locations & 60s offline detection | done and verified | In-memory store pings and >60s `OFFLINE` sweep verified live on Azure *(optional `RedisGeoLocationStore` mode is implemented, not verified live)* |
| **M4** | Async dispatch, 30s timeout & race safety | done and verified | Async offer, accept, double-accept `409`, 30s expiry & re-offer verified live on Azure |
| **M5** | Live tracking (SSE) & ETA | done and verified | `GET /api/orders/{id}/track` SSE snapshot with coords and ETA verified live on Azure |
| **M6** | Signed idempotent payment webhook | done and verified | Valid HMAC `processed`, duplicate `duplicate`, invalid/missing/stale `401` verified live on Azure |
| **M7** | AI support & delay classification | implemented, not verified live | Live Groq returned `SPRING_AI_WITH_LIVE_TOOLS` locally; Azure currently returns `LIVE_ORDER_DATA_FALLBACK`, and admin delay endpoints require an admin login |
| **G1** | Integration tests for dispatch races | done and verified | `OrderPulsePostgresIntegrationTest` runs real PostgreSQL 16 via Testcontainers in GitHub Actions CI |
| **G2** | Load simulator (300 orders, 100 riders) | implemented, not verified live | `scripts/simulate.py` syntax-checked and updated with chunked seeding, `PICKED_UP → DELIVERED`, `429`/`5xx` counters, and fail checks; full 300-order live run not completed |
| **Bonus** | 2-order route batching | implemented, not verified live | Implemented in `DispatchService` (pickup ≤ 1.5 km, dropoff ≤ 2.5 km); dedicated live 2-order batch demo not executed on Azure |
| **Bonus** | Surge-aware assignment | done and verified | `GET /api/dispatch/surge` returned live `surgeMultiplier: 1.25` and `AcceptOfferResponse` returned `1.75` on Azure |
| **Bonus** | Rate limiting | implemented, not verified live | Unit-tested (1,000 order requests pass; register/AI return `429`); `429` threshold not deliberately triggered on Azure |

---

## AI Usage Log

- **Antigravity:** Implemented code fixes, unit and Testcontainers integration tests, Groq integration, live endpoint verification, and README/OpenAPI documentation updates.
- **Claude:** Performed code review, wrote fix prompts, ran the smoke test, and drafted `ARCHITECTURE.md`.
- **My own work:** Designed the modular Spring Boot architecture (order state machine, idempotency, pessimistic-lock dispatch with offer expiry and fair rider rotation, spatial location store with Redis GEO option, SSE tracking with ETA, signed payment webhook, and grounded AI support); implemented the services, REST/OpenAPI contract, eval seeding hook, JUnit/Testcontainers tests, load simulator, and Docker/Azure deployment pipeline; verified the live API end to end and cleaned up the error-handling and cancellation edge cases.

---

## Complete Project File Architecture

Below is the complete repository structure (excluding generated directories such as `target/`, `.git/`, IDE caches, and local `.env`):

```text
OrderPulse/
├── .github/
│   └── workflows/
│       └── build-and-deploy.yml                 # GitHub Actions CI/CD (Maven, Docker Hub, Azure Web App)
├── .mvn/
│   └── wrapper/
│       └── maven-wrapper.properties             # Maven Wrapper configuration
├── scripts/
│   └── simulate.py                              # Load simulator (300 orders, 100 moving riders)
├── src/
│   └── main/
│       ├── java/
│       │   └── com/
│       │       └── OrderPulse/
│       │           ├── OrderPulseApplication.java
│       │           ├── HealthController.java
│       │           ├── Ai/
│       │           │   ├── Config/
│       │           │   │   └── AiConfig.java
│       │           │   ├── Controller/
│       │           │   │   ├── AiAdminController.java
│       │           │   │   ├── AiExceptionHandler.java
│       │           │   │   └── AiSupportController.java
│       │           │   ├── DTO/
│       │           │   │   ├── AdminAiRequest.java
│       │           │   │   ├── AdminAiResponse.java
│       │           │   │   ├── AdminInsightsResponse.java
│       │           │   │   ├── DelayAnalysisRequest.java
│       │           │   │   ├── DelayAnalysisResponse.java
│       │           │   │   ├── SupportHistoryItem.java
│       │           │   │   ├── SupportRequest.java
│       │           │   │   └── SupportResponse.java
│       │           │   ├── Entity/
│       │           │   │   ├── DelayAnalysis.java
│       │           │   │   ├── DelayReason.java
│       │           │   │   └── SupportConversationEntry.java
│       │           │   ├── Repository/
│       │           │   │   ├── DelayAnalysisRepository.java
│       │           │   │   └── SupportConversationRepository.java
│       │           │   ├── Service/
│       │           │   │   ├── AiOperationsService.java
│       │           │   │   ├── AiSupportService.java
│       │           │   │   └── DelayAnalysisService.java
│       │           │   └── Tools/
│       │           │       ├── AdminOperationsTools.java
│       │           │       ├── AiToolAuth.java
│       │           │       ├── DispatchTools.java
│       │           │       ├── OrderTools.java
│       │           │       ├── PaymentTools.java
│       │           │       ├── RestaurantTools.java
│       │           │       └── TrackingTools.java
│       │           ├── Auth/
│       │           │   ├── Config/
│       │           │   │   └── AuthSecurityConfig.java
│       │           │   ├── Controller/
│       │           │   │   └── AuthController.java
│       │           │   ├── DTO/
│       │           │   │   ├── AuthenticatedUser.java
│       │           │   │   ├── AuthResponse.java
│       │           │   │   ├── ChangePasswordRequest.java
│       │           │   │   ├── LoginRequest.java
│       │           │   │   ├── LogoutRequest.java
│       │           │   │   ├── RefreshTokenRequest.java
│       │           │   │   └── RegisterRequest.java
│       │           │   ├── Enums/
│       │           │   │   └── AuthEventType.java
│       │           │   ├── Exception/
│       │           │   │   ├── AccountDisabledException.java
│       │           │   │   ├── AuthExceptionHandler.java
│       │           │   │   ├── ForbiddenOperationException.java
│       │           │   │   ├── InvalidCredentialsException.java
│       │           │   │   └── InvalidTokenException.java
│       │           │   ├── Models/
│       │           │   │   ├── AuthAuditLog.java
│       │           │   │   ├── RefreshToken.java
│       │           │   │   └── RevokedAccessToken.java
│       │           │   ├── Repository/
│       │           │   │   ├── AuthAuditLogRepository.java
│       │           │   │   ├── RefreshTokenRepository.java
│       │           │   │   └── RevokedAccessTokenRepository.java
│       │           │   ├── Security/
│       │           │   │   └── JwtAuthenticationFilter.java
│       │           │   └── Service/
│       │           │       ├── AuthAuditService.java
│       │           │       ├── AuthService.java
│       │           │       ├── JwtService.java
│       │           │       └── TokenHasher.java
│       │           ├── Common/
│       │           │   ├── Config/
│       │           │   │   └── AppProperties.java
│       │           │   ├── GeoUtils.java
│       │           │   ├── OpenApiDocsController.java
│       │           │   └── RateLimitFilter.java
│       │           ├── Dispatch/
│       │           │   ├── Controller/
│       │           │   │   └── DispatchController.java
│       │           │   ├── DTO/
│       │           │   │   ├── AcceptOfferResponse.java
│       │           │   │   ├── OfferSummary.java
│       │           │   │   ├── RiderOffersResponse.java
│       │           │   │   └── SurgeStatusResponse.java
│       │           │   ├── Enums/
│       │           │   │   └── OfferStatus.java
│       │           │   ├── Exception/
│       │           │   │   ├── OfferConflictException.java
│       │           │   │   └── OfferNotFoundException.java
│       │           │   ├── Models/
│       │           │   │   └── DispatchOffer.java
│       │           │   ├── Repository/
│       │           │   │   └── DispatchOfferRepository.java
│       │           │   └── Service/
│       │           │       ├── DispatchQueueWorker.java
│       │           │       └── DispatchService.java
│       │           ├── Eval/
│       │           │   └── EvalController.java
│       │           ├── Location/
│       │           │   ├── DTO/
│       │           │   │   └── RiderLocationRequest.java
│       │           │   ├── Events/
│       │           │   │   └── RiderLocationUpdatedEvent.java
│       │           │   ├── Models/
│       │           │   │   ├── NearbyRider.java
│       │           │   │   └── RiderLocation.java
│       │           │   └── Service/
│       │           │       └── LocationService.java
│       │           ├── Order/
│       │           │   ├── Controller/
│       │           │   │   └── OrderController.java
│       │           │   ├── DTO/
│       │           │   │   ├── CreateOrderRequest.java
│       │           │   │   ├── OrderItemRequest.java
│       │           │   │   ├── OrderItemResponse.java
│       │           │   │   ├── OrderResponse.java
│       │           │   │   ├── OrderStatusHistoryResponse.java
│       │           │   │   └── UpdateOrderStatusRequest.java
│       │           │   ├── Enums/
│       │           │   │   ├── OrderPaymentStatus.java
│       │           │   │   └── OrderStatus.java
│       │           │   ├── Events/
│       │           │   │   ├── OrderReadyEvent.java
│       │           │   │   └── OrderStatusChangedEvent.java
│       │           │   ├── Exception/
│       │           │   │   ├── InvalidOrderRequestException.java
│       │           │   │   ├── InvalidOrderTransitionException.java
│       │           │   │   ├── OrderAccessDeniedException.java
│       │           │   │   ├── OrderExceptionHandler.java
│       │           │   │   ├── OrderNotFoundException.java
│       │           │   │   └── PaymentRequiredException.java
│       │           │   ├── Models/
│       │           │   │   ├── Order.java
│       │           │   │   ├── OrderItem.java
│       │           │   │   └── OrderStatusHistory.java
│       │           │   ├── Repository/
│       │           │   │   ├── OrderItemRepository.java
│       │           │   │   ├── OrderRepository.java
│       │           │   │   └── OrderStatusHistoryRepository.java
│       │           │   └── Service/
│       │           │       └── OrderService.java
│       │           ├── Payment/
│       │           │   ├── Controller/
│       │           │   │   └── PaymentWebhookController.java
│       │           │   ├── Models/
│       │           │   │   └── PaymentEvent.java
│       │           │   ├── Repository/
│       │           │   │   └── PaymentEventRepository.java
│       │           │   └── Service/
│       │           │       └── PaymentWebhookService.java
│       │           ├── Restaurant/
│       │           │   ├── Controller/
│       │           │   │   └── RestaurantController.java
│       │           │   ├── DTO/
│       │           │   │   ├── CreateRestaurantRequest.java
│       │           │   │   ├── MenuItemRequest.java
│       │           │   │   ├── MenuItemResponse.java
│       │           │   │   ├── RestaurantResponse.java
│       │           │   │   ├── UpdateMenuItemAvailabilityRequest.java
│       │           │   │   ├── UpdateRestaurantRequest.java
│       │           │   │   └── UpdateRestaurantStatusRequest.java
│       │           │   ├── Enums/
│       │           │   │   └── RestaurantStatus.java
│       │           │   ├── Exception/
│       │           │   │   ├── InvalidRestaurantRequestException.java
│       │           │   │   ├── MenuItemNotFoundException.java
│       │           │   │   ├── RestaurantAccessDeniedException.java
│       │           │   │   ├── RestaurantExceptionHandler.java
│       │           │   │   └── RestaurantNotFoundException.java
│       │           │   ├── Models/
│       │           │   │   ├── MenuItem.java
│       │           │   │   └── Restaurant.java
│       │           │   ├── Repository/
│       │           │   │   ├── MenuItemRepository.java
│       │           │   │   └── RestaurantRepository.java
│       │           │   └── Service/
│       │           │       └── RestaurantService.java
│       │           ├── Rider/
│       │           │   ├── Controller/
│       │           │   │   └── RiderController.java
│       │           │   ├── DTO/
│       │           │   │   └── RiderResponse.java
│       │           │   ├── Enums/
│       │           │   │   └── RiderStatus.java
│       │           │   ├── Exception/
│       │           │   │   ├── RiderAccessDeniedException.java
│       │           │   │   ├── RiderExceptionHandler.java
│       │           │   │   └── RiderNotFoundException.java
│       │           │   ├── Models/
│       │           │   │   └── Rider.java
│       │           │   ├── Repository/
│       │           │   │   └── RiderRepository.java
│       │           │   └── Service/             # Empty package directory
│       │           ├── Tracking/
│       │           │   ├── Controller/
│       │           │   │   └── TrackingController.java
│       │           │   ├── DTO/
│       │           │   │   └── TrackingEventPayload.java
│       │           │   └── Service/
│       │           │       ├── EtaCalculator.java
│       │           │       └── TrackingService.java
│       │           └── User/
│       │               ├── Config/
│       │               │   └── UserServiceConfig.java
│       │               ├── Controller/
│       │               │   └── UserController.java
│       │               ├── Dto/
│       │               │   ├── CreateUserRequest.java
│       │               │   ├── UpdateUserRequest.java
│       │               │   ├── UpdateUserStatusRequest.java
│       │               │   ├── UserAddressRequest.java
│       │               │   ├── UserAddressResponse.java
│       │               │   └── UserResponse.java
│       │               ├── Enums/
│       │               │   ├── Role.java
│       │               │   └── UserStatus.java
│       │               ├── Exception/
│       │               │   ├── ApiErrorResponse.java
│       │               │   ├── EmailAlreadyExistsException.java
│       │               │   ├── InvalidUserRequestException.java
│       │               │   ├── UserAddressNotFoundException.java
│       │               │   ├── UserExceptionHandler.java
│       │               │   └── UserNotFoundException.java
│       │               ├── Mapper/               # Empty package directory
│       │               ├── Models/
│       │               │   ├── User.java
│       │               │   └── UserAddress.java
│       │               ├── Repository/
│       │               │   ├── UserAddressRepository.java
│       │               │   └── UserRepository.java
│       │               └── Service/
│       │                   └── UserService.java
│       └── resources/
│           ├── application.properties           # Externalized Spring Boot & Spring AI config
│           ├── db/
│           │   └── migration/
│           │       └── V1__create_ai_tables.sql # PostgreSQL DDL for AI tables
│           ├── static/                          # Empty directory
│           └── templates/                       # Empty directory
│   └── test/
│       └── java/
│           └── com/
│               └── OrderPulse/
│                   ├── OrderPulsePostgresIntegrationTest.java # Testcontainers PostgreSQL 16 ITs (7 scenarios)
│                   ├── Auth/Config/
│                   │   └── AdminBootstrapRunnerTest.java
│                   ├── Common/
│                   │   ├── Phase3LocationAndRateLimitTest.java
│                   │   └── Phase4ContractTest.java
│                   ├── Dispatch/Service/
│                   │   └── DispatchServiceTest.java
│                   └── User/Controller/
│                       └── UserControllerSecurityTest.java
├── .env.example                                 # Sample environment configuration template
├── .gitattributes
├── .gitignore
├── Dockerfile                                   # Eclipse Temurin 21 JRE container build
├── HELP.md
├── mvnw                                         # Maven Wrapper (Unix)
├── mvnw.cmd                                     # Maven Wrapper (Windows)
├── pom.xml                                      # Maven dependencies & build plugins
└── README.md
```

> **Note:** Unit tests and Testcontainers PostgreSQL integration tests (`OrderPulsePostgresIntegrationTest`) live under `src/test/java/`. `OrderPulsePostgresIntegrationTest` uses `@Testcontainers(disabledWithoutDocker = true)` so it runs against real PostgreSQL 16 in CI / Docker-enabled machines and skips cleanly when Docker is unavailable locally. `com.OrderPulse.Rider.Service`, `com.OrderPulse.User.Mapper`, `src/main/resources/static`, and `src/main/resources/templates` currently contain no files.

### Package Responsibilities

| Package | Responsibility |
| --- | --- |
| `com.OrderPulse` | Application bootstrap (`OrderPulseApplication`) and `/health` endpoint (`HealthController`). |
| `com.OrderPulse.Auth` | Stateless JWT authentication, BCrypt password hashing, refresh-token rotation with reuse detection, JTI revocation, audit logging, and Spring Security configuration. |
| `com.OrderPulse.User` | User CRUD, saved delivery addresses, role/status enums, and shared `ApiErrorResponse` format. |
| `com.OrderPulse.Restaurant` | Restaurant profiles, pickup coordinates, prep times, operating status, and menu item CRUD. |
| `com.OrderPulse.Order` | Order creation with idempotency, state-machine transitions, payment gating, immutable status history, and domain events (`OrderReadyEvent`, `OrderStatusChangedEvent`). |
| `com.OrderPulse.Rider` | Rider entity (shares UUID with `User`), capacity tracking, profile endpoint, location ping endpoint, and offer endpoints. |
| `com.OrderPulse.Location` | In-memory spatial-grid geo index (`~1.1 km` cells), Haversine radius lookup, location persistence, and 60-second offline rider sweep. |
| `com.OrderPulse.Dispatch` | `AFTER_COMMIT` `LinkedBlockingQueue` dispatch workers, race-safe offer acceptance with pessimistic locks, 30-second offer expiry sweep, unassigned retry sweep, route batching, and surge calculation. |
| `com.OrderPulse.Payment` | Signed webhook endpoint with constant-time HMAC-SHA256 verification, replay window validation, and idempotent event storage. |
| `com.OrderPulse.Tracking` | Live SSE subscription management (`SseEmitter`), real-time `snapshot`/`status`/`location` broadcasts, and dynamic ETA calculation. |
| `com.OrderPulse.Ai` | Spring AI `ChatClient` integration (Groq), authorized `@Tool` methods, customer support assistant, async delay classification (`aiExecutor`), and `ADMIN` operational insights. |
| `com.OrderPulse.Common` | Typed configuration properties (`AppProperties`), Haversine math (`GeoUtils`), fixed-window HTTP rate limiter (`RateLimitFilter`), and OpenAPI/Swagger UI endpoints (`OpenApiDocsController`). |
| `com.OrderPulse.Eval` | Feature-flagged (`EVAL_ENABLED`) actor seeding hook (`POST /api/eval/actors`) for automated evaluation and load simulation. |

---

## System Architecture

OrderPulse runs as a modular Spring Boot monolith containerized on Azure App Service and backed by Neon PostgreSQL. All dispatch work, delay classification, and live tracking run asynchronously or off the critical HTTP write path.

```mermaid
flowchart TD
    Clients["Clients (Customer / Restaurant / Rider / Admin / Grader)"] --> RateLimit["RateLimitFilter (Fixed-Window Limiter)"]
    RateLimit --> Security["Spring Security + JwtAuthenticationFilter"]

    Security --> Controllers["REST Controllers (Auth, User, Restaurant, Order, Rider, Dispatch, Payment, Tracking, AI, Eval)"]
    Controllers --> Services["Service Layer (OrderService, DispatchService, LocationService, PaymentWebhookService, AiSupportService)"]

    Services --> Postgres[("PostgreSQL (Neon)")]
    Services -->|"Idempotency-Key unique constraint"| Postgres

    PaymentHook["POST /api/payments/webhook"] -->|"HMAC-SHA256 + timestamp check"| PaymentSvc["PaymentWebhookService"]
    PaymentSvc -->|"Idempotent provider_event_id"| Postgres

    Services -->|"Rider location ping (every 5s)"| LocSvc["LocationService (ConcurrentHashMap + ~1.1 km Spatial Grid)"]
    LocSvc -->|"Scheduled 10s sweep (silent > 60s)"| Postgres
    LocSvc -->|"RiderLocationUpdatedEvent"| TrackingSvc["TrackingService (SSE SseEmitter Registry)"]

    Services -->|"OrderReadyEvent (AFTER_COMMIT)"| Queue["DispatchQueueWorker (LinkedBlockingQueue, 4 daemon threads)"]
    Queue --> DispatchSvc["DispatchService (Surge + Route Batching + Pessimistic Locks)"]
    DispatchSvc --> LocSvc
    DispatchSvc --> Postgres
    DispatchSvc -->|"Scheduled sweeps: expire 2s / retry 3s"| Queue

    Services -->|"OrderStatusChangedEvent"| TrackingSvc
    TrackingSvc -->|"EtaCalculator (live SSE snapshot/status/location)"| Clients

    Services -->|"Async task on aiExecutor"| DelaySvc["DelayAnalysisService"]
    DelaySvc --> Postgres
    Controllers -->|"Authorized @Tool calls (ToolContext)"| AiSupport["AiSupportService / AiOperationsService"]
    AiSupport -->|"Spring AI ChatClient (Groq or Fallback)"| Services
```

---

## Core Features

### JWT Authentication & Refresh-Token Rotation
- Stateless HS256 JWT access tokens issued by `JwtService` with configurable issuer and TTL (`app.jwt.*`).
- Refresh tokens are cryptographically hashed via SHA-256 (`TokenHasher`) before persistence in `refresh_tokens`.
- Rotating a refresh token revokes the old token; reusing an already-revoked refresh token triggers reuse detection and rejects the request with `401 INVALID_TOKEN`.
- Logout records the access token's `jti` in `revoked_access_tokens` and revokes the refresh token; `JwtAuthenticationFilter` rejects revoked JTIs on subsequent requests (`401 TOKEN_REVOKED`).
- All auth events (`REGISTER`, `LOGIN`, `REFRESH`, `LOGOUT`, password changes, failures) are recorded in `auth_audit_logs`.

### Role-Based Authorization
- Supports four roles (`Role`): `CUSTOMER`, `RESTAURANT`, `RIDER`, and `ADMIN`.
- Self-registration as `ADMIN` is rejected (`403 FORBIDDEN`).
- Enforced across controllers and service methods using `@AuthenticationPrincipal AuthenticatedUser` and `@PreAuthorize("hasRole('ADMIN')")` on `AiAdminController`.
- Uniform error payload (`ApiErrorResponse`) with `timestamp`, `status`, `error`, `code`, `message`, `path`, and `details`.

### Restaurant & Menu Management
- `RESTAURANT` owners can create and manage restaurants (`OPEN`, `CLOSED`, `PAUSED`), pickup coordinates, average prep times, and `BigDecimal`-priced menu items with availability and veg flags.
- Ownership checks prevent cross-restaurant modifications (`RestaurantAccessDeniedException`).

### Order Lifecycle & State Transitions
- Enforces legal state transitions inside `OrderService`:
  `PLACED → ACCEPTED → READY → PICKED_UP → DELIVERED` (customers or restaurant owners may cancel until `PICKED_UP`; cancelling supersedes all pending dispatch offers).
- Illegal transitions (e.g., `PLACED → DELIVERED` or cancelling a `DELIVERED` order) are rejected with `409 INVALID_STATE_TRANSITION`.
- Orders cannot move to `ACCEPTED` until `paymentStatus == SUCCEEDED` (`409 PAYMENT_REQUIRED`).
- Every state change writes an immutable audit entry to `order_status_history` and publishes `OrderStatusChangedEvent` (and `OrderReadyEvent` when entering `READY`).

### Idempotent Order Creation
- `POST /api/orders` requires an `Idempotency-Key` header (`400 MISSING_HEADER` if omitted).
- Backed by the database unique constraint `uk_orders_customer_idempotency` on `(customer_id, idempotency_key)`.
- Replaying the same request returns `200 OK` with the original order instead of creating duplicates; concurrent races catching `DataIntegrityViolationException` look up and return the existing order.

### Payment Webhook Security & Replay Protection
- `POST /api/payments/webhook` reads the raw request bytes to compute `HMAC-SHA256(secret, "<t>.<raw body>")` against `X-Signature: t=<unix>,v1=<hex>`.
- Uses constant-time comparison to prevent timing attacks and rejects timestamps outside the configured tolerance window (default `300s`).
- Deduplicates events via unique constraint `uk_payment_events_provider_id` on `provider_event_id`, returning `{"status": "duplicate"}` idempotently.

### Rider Location Tracking & Offline Detection
- `POST /api/riders/{riderId}/location` updates an in-memory `ConcurrentHashMap<UUID, RiderLocation>` and a spatial grid (`0.01°` cells, ~`1.1 km` at the equator) in O(1), persists coordinates/status in PostgreSQL, and publishes `RiderLocationUpdatedEvent`.
- Nearest-rider searches scan only relevant spatial grid cells using Haversine distance (`GeoUtils`).
- A scheduled sweep (`@Scheduled(fixedDelay = 10000)`) evicts riders silent longer than `app.location.offline-after-seconds` (default `60s`) from memory and marks them `OFFLINE` in PostgreSQL.

### Asynchronous Dispatch
- `OrderReadyEvent` (`TransactionPhase.AFTER_COMMIT`) enqueues order IDs into a `LinkedBlockingQueue<UUID>` in `DispatchQueueWorker`.
- Four daemon worker threads (`dispatch-worker`) drain the queue and call `DispatchService.dispatchOrder(orderId)`, expanding the search radius from `initial-radius-km` (`5.0 km`) up to `max-radius-km` (`25.0 km`).
- HTTP requests transitioning an order to `READY` never block waiting for rider matching.

### Rider Offer Expiration & Reassignment
- Pending offers expire after `effectiveOfferTimeoutSeconds` (base default `30s`).
- `@Scheduled(fixedDelay = 2000)` `expireStaleOffers()` marks expired `PENDING` offers as `EXPIRED` and re-enqueues the order for the next nearest eligible rider (excluding riders who already received an offer for that order).
- `@Scheduled(fixedDelay = 3000)` `retryUnassignedReadyOrders()` re-enqueues any `READY` order without an active pending offer or assigned rider.
- Accepting after timeout marks the offer `EXPIRED` (committed via `noRollbackFor = OfferConflictException.class`), re-enqueues the order, and returns `409`.

### Route Batching
- Riders carrying an active order (`READY` or `PICKED_UP`) with spare capacity (`activeOrderCount < capacity`) are evaluated for route-compatible batching.
- A second order qualifies if its pickup is within `1.5 km` and its dropoff is within `2.5 km` of an existing active order, earning a `1.5 km` effective distance scoring bonus.
- Batch metadata is stored on `DispatchOffer` (`batched`, `batchedWithOrderId`) and returned in `AcceptOfferResponse`.

### Surge-Aware Dispatch
- `GET /api/dispatch/surge` exposes live `surgeMultiplier`, `surgeActive`, `waitingReadyOrders`, `activeOnlineRiders`, `effectiveInitialRadiusKm`, and `effectiveOfferTimeoutSeconds`.
- Elevated demand ratios dynamically increase the surge multiplier and widen the initial dispatch search radius; the offer timeout stays fixed at `DISPATCH_OFFER_TIMEOUT_SECONDS`.

### Rate Limiting
- `RateLimitFilter` enforces a configurable per-client fixed-window limit (`RATE_LIMIT_PER_MINUTE`, default `600/min`) returning `429 RATE_LIMITED`.
- AI endpoints use a dedicated tighter limit (`AI_RATE_LIMIT_PER_MINUTE`, default `60/min`).

### SSE Real-Time Tracking
- `GET /api/orders/{orderId}/track` returns `text/event-stream` via Spring `SseEmitter`.
- Sends an immediate `event: snapshot` payload on connect with `orderId`, `status`, `riderId`, `riderLatitude`, `riderLongitude`, `etaMinutes`, `estimatedDeliveryAt`, and `timestamp`.
- Broadcasts live `status` and `location` updates as `OrderStatusChangedEvent` and `RiderLocationUpdatedEvent` fire, recalculating ETA dynamically through `EtaCalculator`.

### Spring AI Customer Support
- `POST /api/support/ask` uses Spring AI `ChatClient` (Groq) with six authorized `@Tool` methods backed strictly by existing backend services (no arbitrary SQL):
  `getOrderDetails`, `getRestaurantStatus`, `getRiderLocation`, `getOrderETA`, `getDispatchStatus`, and `getPaymentStatus`.
- Every tool checks the JWT-derived `AuthenticatedUser` and authorized `orderId` via `AiToolAuth` / `ToolContext`.
- Missing orders or unavailable rider locations are reported explicitly without inventing statuses or ETAs.
- Conversation history is persisted to `support_conversation_history` and returned paginated via `GET /api/support/history`.

### AI-Based Delay Classification
- `DelayAnalysisService` executes asynchronously on the dedicated `aiExecutor` thread pool (core `2`, max `6`, queue `200`), keeping AI latency completely off order creation and dispatch paths.
- Classifies delays into `RESTAURANT_DELAY`, `RIDER_UNAVAILABLE`, `POSSIBLE_TRAFFIC`, `LOCATION_STALE`, `HIGH_DEMAND`, `DISPATCH_DELAY`, or `UNKNOWN`.
- Deduplicates analyses via unique constraint `uk_delay_analyses_order_event` on `(order_id, event_reference)` and separates `verifiedFacts` from model explanations and recommended actions.

### Admin Operational Intelligence
- `AiAdminController` is restricted to `ADMIN` (`@PreAuthorize("hasRole('ADMIN')")`).
- Provides operational Q&A (`POST /api/admin/ai/ask`) via controlled aggregated tools (`AdminOperationsTools`), paginated delay listings (`GET /api/admin/ai/delays`), aggregated insights (`GET /api/admin/ai/insights`), and on-demand idempotent order analysis (`POST /api/admin/ai/analyze/{orderId}`).

---

## Technology Stack

Verified directly from `pom.xml`, `Dockerfile`, and `.github/workflows/build-and-deploy.yml`:

| Category | Technologies |
| --- | --- |
| **Backend** | Java 21, Spring Boot `4.2.1`, Spring Web MVC (`spring-boot-starter-webmvc`), Spring Data JPA, Jakarta Bean Validation, Lombok, Spring Boot Configuration Processor |
| **Database** | PostgreSQL (`org.postgresql:postgresql`), Neon (managed serverless PostgreSQL), Hibernate DDL (`update` default) + SQL migration script (`V1__create_ai_tables.sql`) |
| **Security** | Spring Security (`spring-boot-starter-security`), stateless HS256 JWT (custom `JwtService` + `JwtAuthenticationFilter`), BCrypt password hashing, SHA-256 refresh token hashing, HMAC-SHA256 webhook verification |
| **AI Integration** | Spring AI `2.0.0` (`spring-ai-bom`), OpenAI-compatible starter (`spring-ai-starter-model-openai`) configured for Groq, Spring AI `ChatClient` + `@Tool` calling |
| **Infrastructure & Deployment** | Docker (`eclipse-temurin:21-jre`), Docker Hub, GitHub Actions (`build-and-deploy.yml`), Azure App Service |
| **Testing & Dev Tools** | Maven Wrapper (`./mvnw`), `spring-boot-devtools`, H2 (test scope), Spring Boot test starters (`data-jpa-test`, `security-test`, `validation-test`, `webmvc-test`), Python 3 load simulator (`scripts/simulate.py`) |

---

## API Documentation

Interactive documentation is available at:
- **Swagger UI:** https://orderpulse-btf2e2h2ahe4evdd.eastasia-01.azurewebsites.net/docs
- **OpenAPI 3.0.3 JSON:** https://orderpulse-btf2e2h2ahe4evdd.eastasia-01.azurewebsites.net/v3/api-docs

### Health & Docs

| Method | Endpoint | Purpose | Auth / Role |
| --- | --- | --- | --- |
| `GET` | `/health` | Service health check | Public |
| `GET` | `/docs` | Swagger UI HTML documentation | Public |
| `GET` | `/v3/api-docs` | OpenAPI 3.0.3 specification JSON | Public |

### Auth (`/api/auth`)

| Method | Endpoint | Purpose | Auth / Role |
| --- | --- | --- | --- |
| `POST` | `/api/auth/register` | Register account (`CUSTOMER`, `RESTAURANT`, `RIDER`; `ADMIN` blocked) and issue tokens | Public |
| `POST` | `/api/auth/login` | Authenticate with email/password and issue access + refresh tokens | Public |
| `POST` | `/api/auth/refresh` | Rotate refresh token (with reuse detection) | Public (refresh token body) |
| `POST` | `/api/auth/logout` | Revoke access JWT (`jti`) and refresh token | Public / Bearer JWT |
| `GET` | `/api/auth/me` | Retrieve authenticated user profile | Authenticated |
| `POST` | `/api/auth/change-password` | Change password for current user | Authenticated |

### Users (`/api/users`)

| Method | Endpoint | Purpose | Auth / Role |
| --- | --- | --- | --- |
| `POST` | `/api/users` | Create user | Authenticated |
| `GET` | `/api/users` | List users (paginated, filter by `role`, `status`) | Authenticated |
| `GET` | `/api/users/{userId}` | Get user by ID | Authenticated |
| `PATCH` | `/api/users/{userId}` | Update user profile | Authenticated |
| `PATCH` | `/api/users/{userId}/status` | Update user status | Authenticated |
| `DELETE` | `/api/users/{userId}` | Deactivate user | Authenticated |
| `POST` | `/api/users/{userId}/addresses` | Add saved delivery address | Authenticated |
| `GET` | `/api/users/{userId}/addresses` | List user addresses | Authenticated |
| `GET` | `/api/users/{userId}/addresses/{addressId}` | Get address by ID | Authenticated |
| `PUT` | `/api/users/{userId}/addresses/{addressId}` | Update address | Authenticated |
| `PATCH` | `/api/users/{userId}/addresses/{addressId}/default` | Set default address | Authenticated |
| `DELETE` | `/api/users/{userId}/addresses/{addressId}` | Delete address | Authenticated |

### Restaurants & Menus (`/api/restaurants`)

| Method | Endpoint | Purpose | Auth / Role |
| --- | --- | --- | --- |
| `POST` | `/api/restaurants` | Create restaurant | `RESTAURANT` / `ADMIN` |
| `GET` | `/api/restaurants` | List restaurants (paginated, filter by `status`, `city`) | Authenticated |
| `GET` | `/api/restaurants/mine` | List restaurants owned by caller | Authenticated |
| `GET` | `/api/restaurants/{restaurantId}` | Get restaurant details | Authenticated |
| `PATCH` | `/api/restaurants/{restaurantId}` | Update restaurant | Owner / `ADMIN` |
| `PATCH` | `/api/restaurants/{restaurantId}/status` | Update restaurant status (`OPEN`, `CLOSED`, `PAUSED`) | Owner / `ADMIN` |
| `POST` | `/api/restaurants/{restaurantId}/menu` | Add menu item | Owner / `ADMIN` |
| `GET` | `/api/restaurants/{restaurantId}/menu` | List menu items (`availableOnly` filter) | Authenticated |
| `GET` | `/api/restaurants/{restaurantId}/menu/{itemId}` | Get menu item by ID | Authenticated |
| `PUT` | `/api/restaurants/{restaurantId}/menu/{itemId}` | Update menu item | Owner / `ADMIN` |
| `PATCH` | `/api/restaurants/{restaurantId}/menu/{itemId}/availability` | Toggle menu item availability | Owner / `ADMIN` |
| `DELETE` | `/api/restaurants/{restaurantId}/menu/{itemId}` | Delete menu item | Owner / `ADMIN` |

### Orders & Tracking (`/api/orders`)

| Method | Endpoint | Purpose | Auth / Role |
| --- | --- | --- | --- |
| `POST` | `/api/orders` | Create order (requires `Idempotency-Key` header; `201` created, `200` replay) | Authenticated (`CUSTOMER`) |
| `GET` | `/api/orders` | List caller's orders (paginated, optional `status` filter) | Authenticated |
| `GET` | `/api/orders/{orderId}` | Get order details (includes `id`, `status`, `total`, `paymentStatus`) | Order party / `ADMIN` |
| `POST` | `/api/orders/{orderId}/status` | Transition order state via state machine | Role-checked party / `ADMIN` |
| `GET` | `/api/orders/{orderId}/history` | Get immutable order status history | Order party / `ADMIN` |
| `GET` | `/api/orders/{orderId}/track` | Subscribe to live SSE tracking stream (`text/event-stream`) | Order party / `ADMIN` |

### Riders & Dispatch (`/api/riders`, `/api/dispatch`)

| Method | Endpoint | Purpose | Auth / Role |
| --- | --- | --- | --- |
| `GET` | `/api/riders/{riderId}` | Get rider profile, status, capacity, and active order count | Self (`RIDER`) / `ADMIN` |
| `POST` | `/api/riders/{riderId}/location` | Ingest rider GPS ping (`latitude`, `longitude`) | Self (`RIDER`) / `ADMIN` |
| `GET` | `/api/riders/{riderId}/offers` | Get active pending offers (`{"offers":[{"offer_id","order_id"}]}`) | Self (`RIDER`) / `ADMIN` |
| `POST` | `/api/riders/{riderId}/offers/{offerId}/accept` | Atomically accept dispatch offer (race-safe, supports route batching) | Self (`RIDER`) / `ADMIN` |
| `GET` | `/api/dispatch/surge` | Current surge multiplier, waiting orders, and effective dispatch parameters | Authenticated |

### Payments (`/api/payments`)

| Method | Endpoint | Purpose | Auth / Role |
| --- | --- | --- | --- |
| `POST` | `/api/payments/webhook` | Process signed payment webhook (`X-Signature: t=<unix>,v1=<hex>`) | Public (HMAC signature required) |

### AI Support & Admin Intelligence (`/api/support`, `/api/admin/ai`)

| Method | Endpoint | Purpose | Auth / Role |
| --- | --- | --- | --- |
| `POST` | `/api/support/ask` | Grounded customer delivery assistant with tool calling | Authenticated (owner / `ADMIN`) |
| `GET` | `/api/support/history` | Paginated support conversation history (`Page<SupportHistoryItem>`) | Authenticated |
| `POST` | `/api/admin/ai/ask` | Operational intelligence Q&A using aggregated backend metrics | `ADMIN` |
| `GET` | `/api/admin/ai/delays` | Paginated classified delivery delay records | `ADMIN` |
| `GET` | `/api/admin/ai/insights` | Aggregated delivery delay and operational insights | `ADMIN` |
| `POST` | `/api/admin/ai/analyze/{orderId}` | Trigger idempotent delay analysis for an order | `ADMIN` |

### Evaluation Hook (`/api/eval`)

| Method | Endpoint | Purpose | Auth / Role |
| --- | --- | --- | --- |
| `POST` | `/api/eval/actors` | Seed riders, restaurants (with default menu item), and customers (`EVAL_ENABLED=true`) | Public (feature-flagged) |

### Full Order Flow (Step-by-Step Examples)

```bash
BASE="https://orderpulse-btf2e2h2ahe4evdd.eastasia-01.azurewebsites.net"

# 1. Seed 1 rider, 1 restaurant (with default menu item), and 1 customer
curl -s -X POST "$BASE/api/eval/actors" \
  -H "Content-Type: application/json" \
  -d '{"riders":1,"restaurants":1,"customers":1,"near":{"lat":12.9716,"lng":77.5946},"rider_capacity":2}'

# 2. Fetch menuItemId from GET /api/restaurants/{id}/menu (use returned item.id)
curl -s "$BASE/api/restaurants/<RESTAURANT_ID>/menu" \
  -H "Authorization: Bearer <CUSTOMER_TOKEN>"
# Response: [{ "id": "<MENU_ITEM_ID>", "name": "Eval Combo", "price": 199.00, "available": true }]

# 3. Create an idempotent order (returns 201 on create, 200 on replay)
curl -s -X POST "$BASE/api/orders" \
  -H "Authorization: Bearer <CUSTOMER_TOKEN>" \
  -H "Idempotency-Key: demo-order-001" \
  -H "Content-Type: application/json" \
  -d '{"restaurantId":"<RESTAURANT_ID>","items":[{"menuItemId":"<MENU_ITEM_ID>","quantity":1}],"deliveryAddress":"MG Road","deliveryLatitude":12.9784,"deliveryLongitude":77.6408}'
# Response includes: { "id": "<ORDER_ID>", "status": "PLACED", "total": 199.00, "paymentStatus": "PENDING" }

# 4. Send HMAC-SHA256 signed payment.succeeded webhook (must include matching amount)
# X-Signature: t=<unix_seconds>,v1=<hex HMAC-SHA256(PAYMENT_WEBHOOK_SECRET, "<t>.<raw_body>")>
curl -s -X POST "$BASE/api/payments/webhook" \
  -H "Content-Type: application/json" \
  -H "X-Signature: t=<TS>,v1=<HEX_SIGNATURE>" \
  -d '{"id":"evt_demo_001","type":"payment.succeeded","data":{"order_id":"<ORDER_ID>","amount":199.00}}'

# 5. Restaurant accepts and marks food READY (triggers async dispatch worker)
curl -s -X POST "$BASE/api/orders/<ORDER_ID>/status" \
  -H "Authorization: Bearer <RESTAURANT_TOKEN>" -H "Content-Type: application/json" \
  -d '{"status":"ACCEPTED"}'
curl -s -X POST "$BASE/api/orders/<ORDER_ID>/status" \
  -H "Authorization: Bearer <RESTAURANT_TOKEN>" -H "Content-Type: application/json" \
  -d '{"status":"READY"}'

# 6. Rider pings location ({latitude,longitude} or {lat,lng}), reads offer, accepts
curl -s -X POST "$BASE/api/riders/<RIDER_ID>/location" \
  -H "Authorization: Bearer <RIDER_TOKEN>" -H "Content-Type: application/json" \
  -d '{"lat":12.9716,"lng":77.5946}'
curl -s "$BASE/api/riders/<RIDER_ID>/offers" \
  -H "Authorization: Bearer <RIDER_TOKEN>"
# Response: { "offers": [{ "offer_id": "<OFFER_ID>", "order_id": "<ORDER_ID>" }] }
curl -s -X POST "$BASE/api/riders/<RIDER_ID>/offers/<OFFER_ID>/accept" \
  -H "Authorization: Bearer <RIDER_TOKEN>"

# 7. Customer subscribes to live SSE tracking (status, rider location, ETA)
curl -N "$BASE/api/orders/<ORDER_ID>/track" \
  -H "Authorization: Bearer <CUSTOMER_TOKEN>"

# 8. Rider completes delivery
curl -s -X POST "$BASE/api/orders/<ORDER_ID>/status" \
  -H "Authorization: Bearer <RIDER_TOKEN>" -H "Content-Type: application/json" \
  -d '{"status":"PICKED_UP"}'
curl -s -X POST "$BASE/api/orders/<ORDER_ID>/status" \
  -H "Authorization: Bearer <RIDER_TOKEN>" -H "Content-Type: application/json" \
  -d '{"status":"DELIVERED"}'
```

---

## Database Architecture

OrderPulse uses **PostgreSQL** with JPA entities across 15 tables. Note that `Rider.id` shares the same UUID as its `User` account (`role = RIDER`), while `dispatch_offers`, `payment_events`, `delay_analyses`, and `support_conversation_history` store UUID references by column rather than JPA `@ManyToOne` associations to avoid heavy cross-module coupling.

```mermaid
erDiagram
    users ||--o{ user_addresses : "has"
    users ||--o{ refresh_tokens : "owns"
    users ||--o{ revoked_access_tokens : "revokes"
    users ||--o{ auth_audit_logs : "audits"
    users ||--o{ restaurants : "owns"
    users ||--o{ orders : "places"
    users ||--o| riders : "shared UUID"

    restaurants ||--o{ menu_items : "serves"
    restaurants ||--o{ orders : "receives"

    orders ||--o{ order_items : "contains"
    orders ||--o{ order_status_history : "logs"
    orders ||--o{ dispatch_offers : "order_id ref"
    orders ||--o{ payment_events : "order_id ref"
    orders ||--o{ delay_analyses : "order_id ref"
    orders ||--o{ support_conversation_history : "order_id ref"

    riders ||--o{ dispatch_offers : "rider_id ref"
    riders ||--o{ orders : "rider_id ref"
```

### Entities, Constraints & Indexes

| Table (`Entity`) | Responsibility | Key Constraints & Indexes |
| --- | --- | --- |
| `users` (`User`) | Accounts, roles, BCrypt hash, optimistic `@Version` | `uk_users_email`, `idx_users_phone`, `idx_users_role_status` |
| `user_addresses` (`UserAddress`) | Saved customer delivery coordinates | `fk_user_addresses_user`, `idx_user_addresses_user_id`, `idx_user_addresses_user_default` |
| `refresh_tokens` (`RefreshToken`) | SHA-256 hashed refresh tokens and rotation chain | `uk_refresh_tokens_hash`, `fk_refresh_tokens_user`, `idx_refresh_tokens_user_id`, `idx_refresh_tokens_expires_at` |
| `revoked_access_tokens` (`RevokedAccessToken`) | Revoked JWT `jti` blocklist for logout | `uk_revoked_access_tokens_jti`, `fk_revoked_access_tokens_user`, `idx_revoked_access_tokens_expires_at`, `idx_revoked_access_tokens_user_id` |
| `auth_audit_logs` (`AuthAuditLog`) | Immutable security & auth event trail | `fk_auth_audit_logs_user`, `idx_auth_audit_logs_user_created`, `idx_auth_audit_logs_event_created` |
| `restaurants` (`Restaurant`) | Store profiles, pickup lat/lng, prep time, `@Version` | `fk_restaurants_owner`, `idx_restaurants_owner_id`, `idx_restaurants_status_city`, `idx_restaurants_lat_lng` |
| `menu_items` (`MenuItem`) | Dishes, prices (`10,2`), availability, veg flag | `fk_menu_items_restaurant`, `idx_menu_items_restaurant_id`, `idx_menu_items_restaurant_available` |
| `riders` (`Rider`) | Rider status, capacity, active count, last GPS, `@Version` | `PK = id` (matches `users.id`), `idx_riders_status_last_location` |
| `orders` (`Order`) | Order aggregate, totals, payment status, timestamps, `@Version` | `uk_orders_customer_idempotency (customer_id, idempotency_key)`, `fk_orders_customer`, `fk_orders_restaurant`, `idx_orders_customer_id`, `idx_orders_restaurant_id`, `idx_orders_rider_id`, `idx_orders_status_placed` |
| `order_items` (`OrderItem`) | Line-item price & quantity snapshots | `fk_order_items_order`, `idx_order_items_order_id` |
| `order_status_history` (`OrderStatusHistory`) | Immutable transition log with actor & reason | `fk_order_history_order`, `idx_order_history_order_changed` |
| `dispatch_offers` (`DispatchOffer`) | Offer TTL, acceptance state, batching & surge metadata, `@Version` | `idx_dispatch_offers_rider_status`, `idx_dispatch_offers_order_status`, `idx_dispatch_offers_status_expires` |
| `payment_events` (`PaymentEvent`) | Idempotent webhook processing ledger | `uk_payment_events_provider_id (provider_event_id)`, `idx_payment_events_order_id` |
| `delay_analyses` (`DelayAnalysis`) | AI delay classifications, confidence (`0.0–1.0`), verified facts | `uk_delay_analyses_order_event (order_id, event_reference)`, `idx_delay_analyses_order_id`, `idx_delay_analyses_reason_analyzed`, `idx_delay_analyses_analyzed_at` |
| `support_conversation_history` (`SupportConversationEntry`) | Grounded customer support Q&A log | `idx_support_history_user_created`, `idx_support_history_order_id` |

Schema DDL for the two AI tables is also versioned in [`src/main/resources/db/migration/V1__create_ai_tables.sql`](./src/main/resources/db/migration/V1__create_ai_tables.sql).

---

## Installation and Local Setup

### Prerequisites
- **Java 21** (Eclipse Temurin recommended)
- **Maven** (or use the bundled `./mvnw` / `mvnw.cmd` wrapper)
- **PostgreSQL** (local instance or Neon serverless PostgreSQL)
- **Python 3** (optional, only for running `scripts/simulate.py`)

### Steps

1. **Clone the repository**
   ```bash
   git clone https://github.com/satyam6203/OrderPulse.git
   cd OrderPulse
   ```

2. **Provision PostgreSQL**
   Create an empty PostgreSQL database (or Neon branch). By default, `spring.jpa.hibernate.ddl-auto` is set to `update` (`DDL_AUTO`), so tables are created automatically on startup.

3. **Provide runtime configuration**
   Set the required configuration keys in your environment (or a gitignored local `.env` properties file, imported via `spring.config.import=optional:file:.env[.properties]` in `application.properties`):

   | Variable | Purpose | Default |
   | --- | --- | --- |
   | `DATABASE_URL` | PostgreSQL JDBC URL | Required |
   | `DATABASE_USERNAME` | PostgreSQL username | Required |
   | `DATABASE_PASSWORD` | PostgreSQL password | Required |
   | `JWT_SECRET` | HS256 signing secret (at least 32 bytes) | Required |
   | `JWT_ISSUER` | JWT issuer claim | `orderpulse` |
   | `JWT_ACCESS_TTL_SECONDS` | Access token lifetime (seconds) | `900` |
   | `JWT_REFRESH_TTL_SECONDS` | Refresh token lifetime (seconds) | `604800` |
   | `PAYMENT_WEBHOOK_SECRET` | HMAC-SHA256 webhook verification secret | Empty (must be set for webhooks) |
   | `PAYMENT_WEBHOOK_TOLERANCE_SECONDS` | Max webhook timestamp drift (seconds) | `300` |
   | `EVAL_ENABLED` | Enables `POST /api/eval/actors` (`true` for test/eval deployments) | `false` |
   | `ADMIN_EMAIL` | Optional email to bootstrap the first `ADMIN` account | Empty |
   | `ADMIN_PASSWORD` | Optional password (min 8 chars) for first `ADMIN` account | Empty |
   | `ADMIN_FULL_NAME` | Display name for bootstrapped `ADMIN` account | `System Admin` |
   | `REDIS_URL` | Optional Redis URI (`redis://` or `rediss://`) to enable `RedisGeoLocationStore` | Empty (in-memory) |
   | `TRUST_PROXY_HEADERS` | Trust `X-Forwarded-For` for rate limiting when behind a trusted proxy | `false` |
   | `PORT` | HTTP server port | `8080` |
   | `DDL_AUTO` | Hibernate schema management mode | `update` |
   | `RIDER_OFFLINE_AFTER_SECONDS` | Rider silence threshold before `OFFLINE` | `60` |
   | `DISPATCH_OFFER_TIMEOUT_SECONDS` | Base dispatch offer expiration window | `30` |
   | `DISPATCH_INITIAL_RADIUS_KM` | Initial nearest-rider search radius | `5.0` |
   | `DISPATCH_MAX_RADIUS_KM` | Max expanded search radius | `25.0` |
   | `RATE_LIMIT_ENABLED` | Enable per-client rate limiting | `true` |
   | `RATE_LIMIT_PER_MINUTE` | General HTTP requests per minute | `600` |
   | `AI_RATE_LIMIT_PER_MINUTE` | AI endpoint requests per minute | `60` |
   | `AI_ENABLED` | Enable live Groq calls | `false` |
   | `GROQ_API_KEY` | Groq API key (optional) | Empty |
   | `GROQ_BASE_URL` | Groq OpenAI-compatible base URL | `https://api.groq.com/openai/v1` |
   | `AI_MODEL` | Groq model identifier | `openai/gpt-oss-20b` |
   | `AI_TEMPERATURE` | Model sampling temperature | `0.1` |
   | `AI_TIMEOUT_SECONDS` | AI request timeout (seconds) | `15` |
   | `AI_MAX_RETRIES` | Controlled AI retry count | `1` |

   *(Never commit real passwords, JWT secrets, webhook secrets, or API keys.)*

4. **Build and run tests**
   ```bash
   ./mvnw clean package
   ```
   *(On Windows PowerShell, use `.\mvnw.cmd clean package`.)*

5. **Start the application**
   ```bash
   ./mvnw spring-boot:run
   ```

6. **Verify locally**
   - Health: `http://localhost:8080/health`
   - Swagger UI: `http://localhost:8080/docs`
   - OpenAPI JSON: `http://localhost:8080/v3/api-docs`

7. **Run the load simulator** (paces 300 orders over 2 minutes, completes `PICKED_UP → DELIVERED`, seeds actors in chunks, counts HTTP `429`/`5xx`, and exits non-zero on any double assignment or capacity violation)

   Against the **live Azure deployment**:
   ```bash
   py scripts/simulate.py --base-url https://orderpulse-btf2e2h2ahe4evdd.eastasia-01.azurewebsites.net --orders 300 --riders 100
   ```

   Against a **local instance**:
   ```bash
   python scripts/simulate.py --base-url http://localhost:8080 --orders 300 --riders 100
   ```

---

## Azure Deployment and CI/CD

### Deployment Architecture
- **Container Image:** [`Dockerfile`](./Dockerfile) packages the compiled Spring Boot fat JAR into `eclipse-temurin:21-jre`, exposing port `8080` and running `java -jar /app/app.jar`.
- **Database:** Hosted serverless **Neon PostgreSQL** configured via `DATABASE_URL`, `DATABASE_USERNAME`, and `DATABASE_PASSWORD` in Azure App Service settings.
- **Hosting:** **Azure App Service** serving the live backend at `https://orderpulse-btf2e2h2ahe4evdd.eastasia-01.azurewebsites.net/`.

### GitHub Actions Pipeline (`.github/workflows/build-and-deploy.yml`)
Triggered on pushes to `main`:
1. **`build` job:** Checks out code, sets up Temurin JDK 21 with Maven caching, runs `./mvnw clean package`.
2. **`deploy` job (`needs: build`):** Rebuilds JAR with `-DskipTests`, logs into Docker Hub (`DOCKERHUB_USERNAME`, `DOCKERHUB_TOKEN`), builds and pushes `<user>/orderpulse:<sha>` and `<user>/orderpulse:latest`, authenticates to Azure via OIDC (`AZURE_CLIENT_ID`, `AZURE_TENANT_ID`, `AZURE_SUBSCRIPTION_ID`), and deploys via `azure/webapps-deploy@v3`.

> **Pipeline note:** The workflow deploys to `app-name: OrderPulse` and gates deployment behind the `build` job (`needs: build`).

### Required Azure App Service Settings
Configure these keys inside Azure App Service → Environment variables:
- `DATABASE_URL`, `DATABASE_USERNAME`, `DATABASE_PASSWORD`
- `JWT_SECRET`
- `PAYMENT_WEBHOOK_SECRET=whsec_aiopen_r2_test` *(required value for the automated evaluation test deployment; use a strong rotated secret in production)*
- `EVAL_ENABLED=true` *(for the automated evaluation test deployment; keep `false` outside evaluation)*
- Optional: `ADMIN_EMAIL`, `ADMIN_PASSWORD`, `REDIS_URL`, `TRUST_PROXY_HEADERS`
- Optional AI keys: `AI_ENABLED`, `GROQ_API_KEY`, `GROQ_BASE_URL`, `AI_MODEL`, `AI_TEMPERATURE`, `AI_TIMEOUT_SECONDS`, `AI_MAX_RETRIES`

> **CI gate:** The `build` job in `.github/workflows/build-and-deploy.yml` runs `./mvnw clean package` (executing unit and Testcontainers PostgreSQL tests on `ubuntu-latest` where Docker is available), and `deploy` declares `needs: build`, so any failing test blocks deployment.

---

## Testing and Verification

### Live Azure End-to-End QA Results

The following results come from a **live end-to-end QA suite** executed against the deployed Azure environment (`https://orderpulse-btf2e2h2ahe4evdd.eastasia-01.azurewebsites.net/`), **not** unit tests:

| Metric | Count |
| --- | ---: |
| **Total tests recorded** | **73** |
| **Passed** | **72** |
| **Failed** | **0** |
| **Skipped** | **1** |

- **Verified end-to-end lifecycle:**
  `PLACED` → payment webhook (`HMAC-SHA256` verified & idempotent) → `ACCEPTED` → `READY` → asynchronous dispatch offer → rider acceptance (including 30s offer expiry & re-offer to next rider) → live SSE tracking with recalculated ETA → `PICKED_UP` → `DELIVERED` (with rider capacity released back to `0/2`).
- **Additional verified areas:** Health/OpenAPI docs, JWT register/login/refresh-rotation/reuse-detection/logout/revocation, RBAC isolation across customers/riders/restaurants, `Idempotency-Key` replay, illegal state transition blocking, >60s silent rider `OFFLINE` sweep, `POST /api/eval/actors`, grounded `POST /api/support/ask` (including missing order with zero invented status), paginated `GET /api/support/history`, and `ADMIN`-only guards on `/api/admin/ai/*`.
- **Skipped test (1):** Positive `ADMIN` access to `/api/admin/ai/*` was skipped because self-registration as `ADMIN` is properly forbidden (`403`) and no pre-seeded admin credentials were provided.

These live checks validate core API behavior and critical flows on the current deployment, but do not claim coverage of every possible production edge case or sustained peak-load scenario.

---

## Engineering Highlights

- **Preventing double rider assignment:** `DispatchService.dispatchOrder` and `acceptOffer` both acquire `PESSIMISTIC_WRITE` row locks in a strict deterministic order (`Order` → `Rider` → `DispatchOffer`). Candidate lookup uses one batched `findAllById` and one grouped `countPendingOffersByRiderIds` query, filters out full riders before any limit (no premature 25-rider cap), detaches the pre-read `Rider` before locking so `SELECT ... FOR UPDATE` always reads fresh committed state, and re-checks capacity under the lock. A repeat accept by the same rider for an already `ACCEPTED` offer returns `200 OK` idempotently without double-counting capacity.
- **Handling late accepts & fair rotation (30s timeout):** Offer timeout is strictly fixed at `DISPATCH_OFFER_TIMEOUT_SECONDS` (30s); surge only adjusts search radius, never the timeout. Accepting after expiry marks the offer `EXPIRED` (committed via `noRollbackFor = OfferConflictException.class`), enqueues the order after commit (`enqueueAfterCommit` with queue deduplication), and returns `409 OFFER_EXPIRED`. Eligible riders are ranked by **fewest `EXPIRED` offers for the order**, then shortest effective distance (rotating `A, B, A, B` across non-responding riders), while riders rejected only for capacity stay eligible at `0` expired offers.
- **Preventing rider over-capacity:** Under the locked `Rider` row, `acceptOffer` verifies `rider.activeOrderCount < rider.capacity` before assigning and incrementing `activeOrderCount`. Completing or cancelling an order decrements the count under a pessimistic lock.
- **Non-blocking asynchronous dispatch:** Order readiness triggers `OrderReadyEvent` (`AFTER_COMMIT`), pushing unique order IDs into a `LinkedBlockingQueue` drained by 4 daemon worker threads. Combined with scheduled expiry (`2s`) and retry (`3s`) sweeps, HTTP threads never block on matching.
- **Fast evaluation seeding:** `POST /api/eval/actors` hashes the batch password once per request, skips redundant per-row email-existence checks, batch-saves users/riders/restaurants/menu items with `saveAll(...)`, and issues JWTs directly in memory via `AuthService.issueEvalAccessTokenFast`.
- **How location writes scale:** Rider pings go through the `LocationStore` interface — using `RedisGeoLocationStore` (Redis GEO + 60s last-seen TTL) when `REDIS_URL` is configured, or `InMemoryLocationStore` (O(1) `ConcurrentHashMap` + `0.01°` / ~`1.1 km` spatial grid) otherwise. Pings do not write to Postgres on every 5-second update; dirty coordinates flush periodically via a targeted JPQL query (`updateLocationWithoutVersion`) that leaves `@Version` untouched so pings never collide with dispatch accepts. `RateLimitFilter` exempts authenticated rider `/location` and `/offers` requests, authenticated `/api/orders/**`, `/api/payments/webhook`, and `/api/eval/actors`, while keeping limits on login, register, and AI endpoints (and only trusting `X-Forwarded-For` when `TRUST_PROXY_HEADERS=true`).
- **Async ordered SSE tracking:** `TrackingService` dispatches SSE events off the request thread across 8 single-threaded lanes hashed by `orderId`, guaranteeing FIFO delivery per order while permitting `DispatcherType.ASYNC` / `ERROR` so SSE dispatches and error paths never produce false `401`s.
- **Payment webhook integrity:** Raw request bytes are verified against `X-Signature` using constant-time HMAC-SHA256 comparison, timestamp replay bounds, required/matching `data.amount` on `payment.succeeded`, and unique `provider_event_id` constraints before unlocking order acceptance.
- **Authorized, grounded AI support:** Spring AI `@Tool` methods validate JWT identity and order ownership inside `ToolContext` before reading backend services. `orderId` is optional on `POST /api/support/ask` (defaults to caller's latest active order). Customer messages never trigger arbitrary SQL, and unknown orders return explicit non-hallucinated responses.
- **Graceful AI fallback:** When `AI_ENABLED=false` or the Groq provider times out/fails, support and delay-analysis endpoints stay operational by falling back cleanly to verified live backend facts (`LIVE_ORDER_DATA` / `VERIFIED_RULES`).

---

## Evaluation Contract & Feature Checklist

| Requirement | Implementation |
| --- | --- |
| **M1** Auth, roles, validation & uniform errors | `AuthController`, `UserController` (admin/owner RBAC), `AdminBootstrapRunner`, `GlobalExceptionHandler` (`ApiErrorResponse`) |
| **M2** Order state machine & idempotency | `OrderService`, unique `(customer_id, idempotency_key)` constraint, `POST /api/orders`, `POST /api/orders/:id/status` |
| **M3** High-frequency rider locations & 60s offline sweep | `LocationStore` (`RedisGeoLocationStore` / `InMemoryLocationStore`), `updateLocationWithoutVersion`, `POST /api/riders/:id/location` |
| **M4** Async race-safe dispatch & 30s timeout | `DispatchQueueWorker`, `DispatchService` (`Order → Rider → Offer` locking, fair rotation, batched queries), `GET /api/riders/:id/offers`, `POST /api/riders/:id/offers/:offerId/accept` |
| **M5** Live tracking & dynamic ETA | `TrackingController`, `TrackingService` (8 ordered async SSE lanes), `EtaCalculator`, `GET /api/orders/:id/track` |
| **M6** Signed idempotent payment webhook | `PaymentWebhookController`, `PaymentWebhookService` (constant-time HMAC-SHA256, replay window, amount check, `provider_event_id` dedup) |
| **M7** Grounded AI support & delay classification | `AiSupportService` (6 authorized `@Tool` calls, optional `orderId`), `DelayAnalysisService` (`aiExecutor`), `AiAdminController` |
| **G1** Integration tests for dispatch races | `OrderPulsePostgresIntegrationTest` (Testcontainers PostgreSQL 16, runs automatically in GitHub Actions CI) |
| **G2** Load simulator (300 orders, 100 riders) | `scripts/simulate.py` (chunked seeding, `PICKED_UP → DELIVERED`, `429`/`5xx` counters, double-assignment/capacity assertions) |
| **Bonus** Batching, surge-aware dispatch, rate limiting | Route batching in `DispatchService`, `GET /api/dispatch/surge`, `RateLimitFilter` (fleet-safe exemptions) |
| **OpenAPI Docs** | Full OpenAPI 3.0.3 schemas & examples at `/v3/api-docs` and interactive Swagger UI at `/docs` |

---

## Demonstrating Bonus Features Live

All three bonus features can be verified directly against the deployed Azure app (`BASE="https://orderpulse-btf2e2h2ahe4evdd.eastasia-01.azurewebsites.net"`):

### 1. 2-Order Route Batching
1. Seed `1` rider (`rider_capacity: 2`), `1` restaurant, and `2` customers via `POST /api/eval/actors` near `{ "lat": 12.9716, "lng": 77.5946 }`.
2. Create **2 orders** from that restaurant with dropoffs within `2.5 km` of each other (e.g. `12.975, 77.598` and `12.978, 77.600`), pay both via signed webhooks, and advance both to `ACCEPTED → READY`.
3. Poll `GET /api/riders/{id}/offers` and accept both offers via `POST /api/riders/{id}/offers/{offerId}/accept`.
4. The 2nd accept response shows `"batched": true` and `"batchedWithOrderId": "<FIRST_ORDER_ID>"`.

### 2. Surge-Aware Assignment
1. Call `GET /api/dispatch/surge` with any JWT to inspect baseline `surgeMultiplier` (`1.0`), `surgeActive` (`false`), and `effectiveInitialRadiusKm` (`5.0`).
2. Seed `1` rider and mark `3+` orders `READY` without accepting them.
3. Call `GET /api/dispatch/surge` again — `surgeMultiplier` increases (`> 1.25`), `surgeActive` flips to `true`, and `effectiveInitialRadiusKm` expands (while `effectiveOfferTimeoutSeconds` stays fixed at `30`).

### 3. Rate Limiting
1. Send more than `AI_RATE_LIMIT_PER_MINUTE` (default `60`) requests within 60s to `POST /api/support/ask` (or exceed `RATE_LIMIT_PER_MINUTE` on `POST /api/auth/login`).
2. Responses include `X-RateLimit-Limit` / `X-RateLimit-Remaining` headers and return `HTTP 429` with `{"code":"RATE_LIMITED",...}` once the cap is exceeded.
3. Authenticated `/api/orders/**`, `/api/riders/{id}/location`, `/api/riders/{id}/offers/**`, `/api/payments/webhook`, and `/api/eval/actors` are intentionally exempt so fleets and graders are never throttled.
