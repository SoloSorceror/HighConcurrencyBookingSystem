# High-Concurrency Ticket & Seat Booking System

[![CI](https://github.com/SoloSorceror/HighConcurrencyBookingSystem/actions/workflows/ci.yml/badge.svg)](https://github.com/SoloSorceror/HighConcurrencyBookingSystem/actions/workflows/ci.yml)

Full-stack ticket and seat reservation system built with **Java 21**, **Spring Boot 4.2**, **MySQL 8.4**, **Redis 7**, **Apache Kafka 4.4**, **Mailpit**, and a **React + Vite** web client.

Designed to stay consistent under seat stampedes, slow/crashing payment gateways, duplicate requests, and Redis restarts without holding database locks across network I/O.

> **Project history:** I built this in a local Git repository and pushed it to GitHub on Dec 4, 2026 as a set of module-by-module commits, which is why they share a timestamp. Later work is committed here as I do it; see [CHANGELOG.md](./CHANGELOG.md).

---

## Tech Stack

| Layer | Technology | Role |
| :--- | :--- | :--- |
| Backend | Java 21, Spring Boot 4.2, Spring Security, Spring Data JPA | Modular REST APIs, stateless JWT auth, validation |
| Database | MySQL 8.4 + Flyway | Core transactional store (`InnoDB`, UTC timestamps) |
| Locking & Cache | Redis 7 + Lua (`acquire_seat_locks.lua`, `release_seat_locks.lua`) | Atomic multi-seat holds, anti-hoarding, read-through catalog cache |
| Messaging | Apache Kafka 4.4 (`booking-events`, `booking-events-dlt`) | Async email notifications with exponential retry & dead-letter topic |
| Notifications | Spring Mail + Mailpit | Confirmation, cancellation, and refund emails in local dev |
| Frontend | React 19, Vite 6, Lucide Icons (`frontend/`) | Show browsing, live seat map, countdown checkout, Admin Studio |
| API Docs & Health | SpringDoc OpenAPI (`/swagger-ui.html`), Actuator (`/actuator/health`) | Live API exploration and service health |
| Testing | JUnit 5, MockMvc, Testcontainers (MySQL, Redis, Kafka, Mailpit) | End-to-end concurrency and failure-recovery integration tests |

---

## Architecture

```mermaid
flowchart LR
    UI["React UI (Vite)"] --> AuthFilter["JWT Filter & RBAC"]
    AuthFilter --> Auth["auth Module"]
    AuthFilter --> Catalog["catalog Module"]
    AuthFilter --> Booking["booking Module"]
    AuthFilter --> Payment["payment Module"]

    Catalog <-->|"Read-Through Cache"| Redis[("Redis 7")]
    Booking <-->|"Lua Atomic Seat Locks (420s TTL)"| Redis

    Auth --> MySQL[("MySQL 8.4 (UTC + Flyway)")]
    Catalog --> MySQL
    Booking --> MySQL
    Payment --> MySQL

    Payment <-->|"Charge / Refund / Status (Non-Tx)"| Gateway["PaymentGateway"]
    Booking -->|"Same-Tx Write"| Outbox["outbox_events"]
    Payment -->|"Same-Tx Write"| Outbox

    Sweeper["BookingExpirySweeper"] -->|"Expire Unpaid Holds"| MySQL
    Reconciler["PaymentReconciler"] -->|"Refund Stuck / Retry Cancel Refunds"| MySQL
    Reconciler --> Gateway

    Poller["OutboxPoller (SKIP LOCKED)"] --> Outbox
    Poller --> Kafka["Kafka (booking-events / -dlt)"]
    Kafka --> Consumer["BookingEventConsumer"]
    Consumer -->|"Idempotency Guard"| Processed["processed_events"]
    Consumer -->|"SMTP"| Mailpit["Mailpit"]
```

---

## Key Concurrency & Reliability Mechanics

- **Atomic Multi-Seat Locks (Redis Lua):** `POST /api/v1/bookings/hold` sorts `showSeatIds` in ascending order before calling `acquire_seat_locks.lua`. The script checks anti-hoarding (`hold:user:{userId}:show:{showId}`) and acquires all seat keys (`lock:show:{showId}:seat:{showSeatId}`) all-or-nothing with a 420s TTL (`uiExpiresAt` at 300s + 120s payment buffer).
- **MySQL CAS Fallback:** Even if Redis flushes mid-flight, seat confirmation executes a conditional update (`UPDATE show_seats SET status = 'BOOKED', booking_id = :bookingId, version = version + 1 WHERE show_id = :showId AND id IN (:seatIds) AND status = 'AVAILABLE'`). If any seat was already taken, the loser booking triggers an automatic gateway refund (`REFUNDED_LATE_PAYMENT`).
- **No DB Locks During Payment Calls:** `PaymentOrchestrationService` separates `initiatePaymentTx` (short DB write for `INITIATED` row), non-transactional `PaymentGateway.charge(...)`, and `confirmBookingAtomicallyTx` / compensation refunds so slow gateways never exhaust HikariCP connections.
- **Background Recovery Workers:**
  - `BookingExpirySweeper` (30s) marks unpaid `PENDING_PAYMENT` bookings past `expires_at` as `EXPIRED`.
  - `PaymentReconciler` (120s) runs a refund-only pass for orphaned `INITIATED` charges and retries failed cancellation refunds with deterministic keys (`refund-{paymentId}`).
  - `OutboxPoller` (2s) claims `PENDING` rows with `FOR UPDATE SKIP LOCKED` and publishes to Kafka; `BookingEventConsumer` deduplicates by `event_id` in `processed_events` before sending SMTP mail.
- **Schedule Overlap Protection:** Show creation acquires a `PESSIMISTIC_WRITE` lock on the target `Screen` row and checks `start_time < :endTime AND end_time > :startTime`, rejecting overlapping shows on the same physical screen (`409 SHOW_TIME_OVERLAP`).

---

## Database Schema (13 Tables)

```mermaid
erDiagram
    cities ||--o{ theatres : has
    theatres ||--o{ screens : contains
    screens ||--o{ seats : defines
    movies ||--o{ shows : scheduled_as
    screens ||--o{ shows : hosts
    shows ||--o{ show_seats : allocates
    seats ||--o{ show_seats : maps_to
    users ||--o{ bookings : places
    shows ||--o{ bookings : for
    bookings ||--o{ booking_seats : locks
    show_seats ||--o{ booking_seats : referenced_by
    bookings ||--o{ payments : settled_by

    cities {
        bigint id PK
        varchar name
        varchar state
    }
    theatres {
        bigint id PK
        bigint city_id FK
        varchar name
    }
    screens {
        bigint id PK
        bigint theatre_id FK
        varchar name
        int total_seats
    }
    seats {
        bigint id PK
        bigint screen_id FK
        varchar row_label
        int seat_number
        varchar seat_type
    }
    movies {
        bigint id PK
        varchar title
        int duration_minutes
        varchar language
    }
    shows {
        bigint id PK
        bigint movie_id FK
        bigint screen_id FK
        datetime start_time
        datetime end_time
        varchar status
    }
    show_seats {
        bigint id PK
        bigint show_id FK
        bigint seat_id FK
        decimal price
        varchar status
        bigint booking_id
        int version
    }
    users {
        bigint id PK
        varchar name
        varchar email
        varchar role
    }
    bookings {
        bigint id PK
        varchar booking_code
        bigint user_id FK
        bigint show_id FK
        varchar idempotency_key
        varchar status
        decimal total_amount
        datetime expires_at
    }
    booking_seats {
        bigint id PK
        bigint booking_id FK
        bigint show_seat_id FK
        decimal seat_price
    }
    payments {
        bigint id PK
        bigint booking_id FK
        varchar idempotency_key
        decimal amount
        varchar status
        varchar gateway_ref
        varchar refund_ref
    }
    outbox_events {
        bigint id PK
        char event_id
        varchar aggregate_type
        bigint aggregate_id
        varchar event_type
        varchar status
    }
    processed_events {
        varchar event_id PK
        datetime processed_at
    }
```

---

## Project Layout

```text
├── docker-compose.yml            # MySQL 8.4 (UTC), Redis 7, Kafka 4.4 (KRaft), Mailpit
├── pom.xml                       # Spring Boot 4.2, Flyway, OpenAPI, Lombok, Testcontainers
├── src/main/java/com/ticketbooking
│   ├── auth/                     # Signup, login, JWT filter, BCrypt, RBAC config
│   ├── catalog/                  # Public browse APIs, Redis cache, live seat map, Admin CRUD
│   ├── booking/                  # Hold/release/cancel flows, Redis Lua lock client, expiry sweeper
│   ├── payment/                  # Non-transactional payment orchestration, mock gateway, reconciler
│   ├── notification/             # Kafka consumer, DLT handler, idempotent email dispatch
│   └── common/                   # Clock, Redis/Kafka/OpenAPI config, outbox poller, exception handler
├── src/main/resources
│   ├── db/migration/             # V1__init_schema.sql (13 InnoDB tables)
│   ├── db/seed/                  # V100__dev_seed.sql (dev-only sample data)
│   └── lua/                      # acquire_seat_locks.lua, release_seat_locks.lua
└── frontend/                     # React + Vite web client & Admin Studio
```

---

## Getting Started

### Prerequisites
- Java 21+
- Node.js 20+
- Docker & Docker Compose

### 1. Start Infrastructure
```bash
docker compose up -d
```

| Service | Port | Notes |
| :--- | :--- | :--- |
| MySQL 8.4 (`ticket_booking`) | `3306` | `ticket_user` / `ticket_pass`, UTC session timezone |
| Redis 7 | `6379` | Seat locks and catalog cache |
| Apache Kafka 4.4 (KRaft) | `9092` | `booking-events` topic (3 partitions) |
| Mailpit | `1025` (SMTP) / `8025` (Web UI) | Local email inbox at `http://localhost:8025` |

### 2. Run Backend (`dev` profile)
```bash
./mvnw spring-boot:run
```
*(Windows PowerShell: `.\mvnw.cmd spring-boot:run`)*

- **Swagger UI:** `http://localhost:8080/swagger-ui.html`
- **Health Check:** `http://localhost:8080/actuator/health`
- **Dev Seed Accounts (`V100__dev_seed.sql`):**
  - User: `rahul@example.com` / `User@123`
  - Admin: `admin@ticketbooking.com` / `Admin@123`

### 3. Run Frontend
```bash
cd frontend
npm install
npm run dev
```
Runs at `http://localhost:5174` and proxies `/api` requests to `http://localhost:8080` (configurable via `VITE_API_TARGET` and `VITE_PORT`).

### 4. Run Integration Tests
Requires Docker running (uses Testcontainers to spin up isolated MySQL, Redis, Kafka, and Mailpit instances):
```bash
./mvnw verify
```

---

## REST API Reference

### Auth (`/api/v1/auth`)
| Method | Path | Access | Summary |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/auth/signup` | Public | Register a new `USER` account and return a JWT |
| `POST` | `/api/v1/auth/login` | Public | Authenticate user/admin and return a JWT |

### Public Catalog (`/api/v1`)
| Method | Path | Access | Summary |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/cities` | Public | List cities (Redis-cached) |
| `GET` | `/api/v1/cities/{cityId}/theatres` | Public | List theatres in a city (Redis-cached) |
| `GET` | `/api/v1/cities/{cityId}/movies` | Public | List movies with upcoming active shows in a city |
| `GET` | `/api/v1/shows` | Public | Search shows by `cityId`, `date` (UTC), optional `movieId`, `theatreId` |
| `GET` | `/api/v1/shows/{showId}/seats` | Public | Live seat map merging MySQL bookings and Redis holds |

### Bookings & Payments (`/api/v1/bookings`)
| Method | Path | Access | Summary |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/bookings/hold` | `ROLE_USER` | Hold 1–10 seats atomically (`Idempotency-Key` required) |
| `POST` | `/api/v1/bookings/{bookingId}/release` | `ROLE_USER` | Release an unpaid hold (blocks with `409` if payment is in flight) |
| `POST` | `/api/v1/bookings/{bookingId}/pay` | `ROLE_USER` | Pay for active hold (`Idempotency-Key` required) |
| `POST` | `/api/v1/bookings/{bookingId}/cancel` | `ROLE_USER` | Cancel confirmed booking, free seats, and trigger refund |
| `GET` | `/api/v1/bookings/my` | `ROLE_USER` | List the current user's bookings |
| `GET` | `/api/v1/bookings/{bookingId}` | `ROLE_USER` | Fetch booking details, seats, and payment records |

> Mock payment gateway `testScenario` values on `/pay`: `SUCCESS` (default), `SLOW_SUCCESS`, `DECLINE`, `CRASH_AFTER_CHARGE`, `REFUND_FAIL_ONCE`.

### Admin Catalog (`/api/v1/admin`)
| Method | Path | Access | Summary |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/admin/cities` | `ROLE_ADMIN` | Create a city and evict city cache |
| `POST` | `/api/v1/admin/theatres` | `ROLE_ADMIN` | Create a theatre and evict city-theatre cache |
| `POST` | `/api/v1/admin/screens` | `ROLE_ADMIN` | Create a screen and generate its seat layout |
| `POST` | `/api/v1/admin/movies` | `ROLE_ADMIN` | Add a movie to the global catalog |
| `POST` | `/api/v1/admin/shows` | `ROLE_ADMIN` | Schedule a non-overlapping show and allocate show seats |
| `GET` | `/api/v1/admin/movies` | `ROLE_ADMIN` | List all movies in the global catalog |
| `GET` | `/api/v1/admin/theatres/{theatreId}/screens` | `ROLE_ADMIN` | List screens and seat counts for a theatre |
| `GET` | `/api/v1/admin/screens/{screenId}/shows` | `ROLE_ADMIN` | List upcoming active shows on a screen |

---

## Test Suite Coverage

| Suite | Coverage |
| :--- | :--- |
| `FoundationIntegrationTest` | Schema migration across all 13 tables, UTC timezone & clock settings, Swagger/Actuator availability |
| `DevSeedMigrationIntegrationTest` | Dev profile sample data seed validation |
| `JwtServiceTest` | Token signing, claim parsing, expiry and tampering checks |
| `AuthAndRbacIntegrationTest` | Signup/login flows, duplicate signup conflicts, `401` and `403` route enforcement |
| `CatalogAndSeatMapIntegrationTest` | Admin CRUD & read APIs, show overlap rejection, Redis cache hit/eviction, live seat map assembly |
| `BookingConcurrencyIntegrationTest` | 100-thread seat stampede, opposite-order multi-seat locking, idempotent retries, Redis flush CAS fallback, anti-hoarding, manual hold release & in-flight payment guard |
| `PaymentAndCancellationIntegrationTest` | Payment decline & retry, concurrent double-cancel safety, concurrent duplicate pay handling, crash-after-charge handling |
| `ReliabilityWorkersIntegrationTest` | Late slow-payment success after the hold expired (automatic compensating refund), `BookingExpirySweeper`, `PaymentReconciler` crash recovery and single-refund race |
| `NotificationPipelineIntegrationTest` | Outbox poller -> Kafka -> Mailpit delivery, duplicate `event_id` filtering, DLT routing on SMTP failure |

---

## Local Benchmarks (`k6`)

Measured locally against the packaged Spring Boot JAR (`-Xms256m -Xmx512m`) backed by Dockerized MySQL 8.4, Redis 7, and Kafka 4.4 on an **AMD Ryzen 7 5800H (8 cores / 16 threads, 15.4 GB RAM, Windows 11)** using native `k6 v2.4.0`. These are end-to-end HTTP numbers for a single app instance on one laptop (load generator on the same machine). They are not production or multi-node figures.

| Workload | Script | Load Profile | Throughput & Outcome | Latency (p50 / p95 / p99) | Error Rate |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **Read Mix** (70% live seat map, 30% cached cities) | [`benchmarks/reads.js`](benchmarks/reads.js) | `50` VUs for `20s` | **`1,674.3 req/s`** (`33,578` total reqs) | Overall: `26.4 ms` / `50.8 ms` / `73.0 ms`<br>`/cities`: `15.5 ms` / `33.4 ms` / `49.2 ms`<br>`/shows/1/seats`: `30.3 ms` / `53.9 ms` / `78.1 ms` | **`0.00%`** |
| **100-User Seat Stampede** (same `showSeatId`) | [`benchmarks/stampede.js`](benchmarks/stampede.js) | `100` concurrent VUs (`1` req each) | **`1` `201 Created`**, **`99` `409 Conflict`** in **`0.4s`** | `294.5 ms` / `363.7 ms` / `373.0 ms` | **`0.00%`** (`0` unexpected/5xx) |
| **Concurrent E2E Checkouts** (`hold` -> `pay`) | [`benchmarks/checkout.js`](benchmarks/checkout.js) | `20` VUs executing `200` checkouts on distinct seats | **`200 / 200` `CONFIRMED`** in **`1.9s`** | `/hold`: `58.4 ms` / `103.3 ms` / `145.5 ms`<br>`/pay`: `116.2 ms` / `178.7 ms` / `211.4 ms`<br>Total flow: `172.8 ms` / `304.9 ms` / `338.5 ms` | **`0.00%`** |

To reproduce locally with the backend running on `http://localhost:8080`:

```bash
k6 run benchmarks/reads.js
k6 run benchmarks/stampede.js
k6 run benchmarks/checkout.js
```

---

## Limitations and Next Steps

- **Single application instance:** the backend is a modular monolith. Seat locks live in Redis, so running several instances should work, but I have not load-tested that.
- **Mock payment gateway:** payments go through a simulated gateway with injectable failure scenarios, not a real provider.
- **Small load profiles:** the benchmarks use 20–100 virtual users on a laptop. Higher-concurrency runs are a next step.

