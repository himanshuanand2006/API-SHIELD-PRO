# API Shield Pro — Intelligent API Gateway & Distributed Traffic Protection Platform

**API Shield Pro** is a full-stack API Gateway and distributed traffic-protection platform designed as a B.Tech minor project and portfolio system. It demonstrates how modern backend systems protect APIs against unauthorized access, traffic spikes, brute-force probes, and abusive IP addresses.

---

## Architecture Overview

```text
+--------------------+      HTTP / CORS       +----------------------------------+
|   React Frontend   | ---------------------> |     Spring Cloud Gateway (8080)  |
|   (Vite + React)   |   X-Admin-Token /      |   Spring Boot 3.3 + WebFlux      |
|   Port 5173 (Nginx)|   X-API-Key            +---------+--------------+---------+
+--------------------+                                  |              |
                                           Lua Scripts  |              | JPA + Flyway
                                                        v              v
                                              +---------------+  +---------------+
                                              |  Redis 7.2    |  | PostgreSQL 16 |
                                              |  Rate Limits  |  | Policies/Keys |
                                              |  Key Cache    |  | IP Rules/Logs |
                                              |  Temp IP Bans |  +---------------+
                                              +---------------+
                                                        |
                                                        v (Allowed Requests)
                                              +---------------+
                                              | Upstream Mock |
                                              | Java 21 (8081)|
                                              +---------------+
```

**Request Processing Flow:**
1. Incoming requests enter **Spring Cloud Gateway** (`IpAndSecurityGlobalFilter`).
2. **CORS preflights (`OPTIONS`)** pass through cleanly with exposed rate-limit headers (`X-RateLimit-Remaining`, `Retry-After`).
3. **Admin Control Plane (`/api/v1/admin/**`)** requires `X-Admin-Token` authentication verified via `AdminTokenWebFilter`.
4. **Consumer API Routes (`/api/products/**`, `/api/orders/**`, `/api/payments/**`, `/api/auth/**`)** pass through:
   - IP Allow/Block check (CIDR rules in PostgreSQL + temporary brute-force bans in Redis) -> `403 Forbidden` if blocked.
   - SHA-256 `X-API-Key` validation (Redis cache -> PostgreSQL fallback + failure counter for brute-force auto-ban) -> `401 Unauthorized` if invalid/missing.
   - Atomic Redis Lua rate limiter (`TOKEN_BUCKET` or `SLIDING_WINDOW`) -> `429 Too Many Requests` if exceeded.
   - Upstream proxy forwarding -> `200 OK` from the mock e-commerce service, with audit events and request logs persisted to PostgreSQL.

---

## Technologies Used

- **Backend & Gateway:** Java 21, Spring Boot 3.3.5, Spring Cloud Gateway, Spring Security (Reactive WebFlux)
- **Database & Migrations:** PostgreSQL 16, Spring Data JPA, Flyway (`V1__init_schema.sql`, `V2__add_auth_route.sql`)
- **Distributed Cache & Rate Limiting:** Redis 7.2 with atomic Lua scripts (`token_bucket.lua`, `sliding_window.lua`)
- **Frontend:** React 18, TypeScript, Vite 5, Tailwind CSS, Nginx
- **Containerization & Testing:** Docker, Docker Compose, JUnit 5, Mockito, WebTestClient

---

## Choose How You Want to Use This Project

1. **[Option 1: Clone / Download & Run Locally](#option-1-clone--download--run-locally)** — Run the complete full-stack system locally with Docker Compose.
2. **[Option 2: View Live Frontend](#option-2-view-live-frontend)** — Open the hosted Vercel frontend URL (requires connecting `VITE_API_BASE_URL` to a live backend instance).

---

## Option 1: Clone / Download & Run Locally

### Local Installation & Prerequisites

- **Git** (or download ZIP from GitHub: **Code -> Download ZIP**)
- **Docker Desktop** with Docker Compose v2 (on Windows, ensure **WSL 2** is enabled)

```bash
git clone https://github.com/himanshuanand2006/API-SHIELD-PRO.git
cd API-SHIELD-PRO
```

*(Optional)* Copy [.env.example](.env.example) to `.env` to customize environment variables before starting:

```powershell
Copy-Item .env.example .env
```

---

### Admin Token Configuration

All administrative endpoints (`/api/v1/admin/**`) require an administrator token set via the `APISHIELD_ADMIN_TOKEN` environment variable on the Java backend:

- Set `APISHIELD_ADMIN_TOKEN` in your `.env` file (never commit `.env` to GitHub).
- When using `docker-compose.yml` locally without a `.env` file, Docker Compose reads `${APISHIELD_ADMIN_TOKEN}` (check `docker-compose.yml` for the local development fallback variable).
- The React frontend **never bundles or stores the token in `localStorage`**. You enter it in the **Administrator Sign In** screen, where it is verified against `GET /api/v1/admin/auth/verify` and kept strictly in browser memory until you click **Sign Out**.

---

### How to Start and Stop the Project (Docker Compose)

**Start the entire 5-service stack (`postgres`, `redis`, `upstream-mock`, `gateway`, `frontend`):**
```bash
docker compose up --build
```
*(Or run in background detached mode: `docker compose up --build -d`)*

Once all 5 containers report `(healthy)`:

| Service | Local URL | Purpose |
|---|---|---|
| **React Control Plane Console** | http://localhost:5173 | Admin dashboard, policies, API keys, IP rules, audit logs, traffic tester |
| **Spring Cloud Gateway** | http://localhost:8080 | API gateway enforcing IP checks, `X-API-Key`, and Redis Lua rate limits |
| **Gateway Health Check** | http://localhost:8080/actuator/health | Spring Boot Actuator health endpoint (`{"status":"UP"}`) |
| **Mock E-Commerce Upstream** | http://localhost:8081 | Upstream endpoints (`/api/products`, `/api/orders`, `/api/payments`, `/api/auth`) |
| **PostgreSQL 16** | `localhost:5432` | Persistent database for policies, keys, IP rules, and audit logs |
| **Redis 7.2** | `localhost:6379` | Distributed Token Bucket / Sliding Window state and temp IP bans |

**Stop containers while keeping your database & Redis data:**
```bash
docker compose stop
```
*(Or remove containers while preserving volumes: `docker compose down`. **Avoid `docker compose down -v` unless you intentionally want to wipe all PostgreSQL and Redis data.**)*

---

### How to Use the Dashboard

1. Open http://localhost:5173 in your browser and verify the sidebar status indicator shows **Connected** (green dot from `/actuator/health`).
2. Enter your configured `APISHIELD_ADMIN_TOKEN` on the **Administrator Sign In** screen and click **Sign In to Control Plane**.
3. **Rate-Limit Policies:** View the seeded `standard-catalog` (`TOKEN_BUCKET`) and `checkout-strict` (`SLIDING_WINDOW`) policies, or create a custom policy.
4. **API Keys:** Issue a new key for a client app and copy the generated `asp_live_*` key immediately (only its SHA-256 hash is stored in PostgreSQL). You can also revoke keys at any time.
5. **Traffic Overview & Live Gateway Traffic Tester:**
   - Paste your active `X-API-Key`, pick `/api/products`, `/api/orders`, `/api/payments`, or `/api/auth`, and click **Send Request** to see real `HTTP 200` responses and `X-RateLimit-Remaining` headers.
   - Click **Test Invalid Key (401)** to verify rejection, **Send Burst (25x)** to trigger real `HTTP 429` throttling, or **Send Brute-Force (12x)** to trigger an automatic temporary IP ban (`HTTP 403`).
   - Click **Reset Demo State** -> **Confirm Reset** to safely clear transient Redis rate-limit buckets and temporary IP bans.
6. **IP Rules & Security Logs:** Add/delete CIDR or IP allow/block rules (`203.0.113.0/24`) and monitor real-time blocked/rate-limited events.

---

### Standalone Offline Fallback (JDK 21+ Only, No Docker)

For systems without Docker, an independent single-process JDK demo server is included in `local-runtime/`:

```powershell
.\scripts\run-tests.cmd
.\scripts\run-local.cmd
```

---

### How to Run Tests

**Run the complete automated test suite with one command** (standalone JDK runtime tests, backend unit tests + JaCoCo, frontend Vitest + coverage + `tsc -b` + Vite build, PostgreSQL/Redis integration tests, and Playwright E2E browser tests):
```powershell
.\scripts\run-all-tests.cmd
```
*(Pass `-UnitOnly` to run offline/unit tests without Docker Compose integration/E2E: `.\scripts\run-all-tests.cmd -UnitOnly`.)*

**Backend Maven Unit & Integration Tests (JUnit 5 + Mockito + JaCoCo):**
```bash
# Via Docker (runs unit tests without needing local Maven installed)
cd backend
docker run --rm -v "${PWD}:/workspace" -w /workspace maven:3.9.9-eclipse-temurin-21-alpine mvn -B test

# Or directly if Maven 3.9+ and JDK 21+ are installed locally
mvn -B test
```

**Frontend Vitest Unit Tests, TypeScript Check & Production Build:**
```bash
cd frontend
npm install
npm run test:coverage
npm run typecheck
npm run build
```

**Playwright Browser End-to-End Tests (`e2e/` against running Docker Compose stack):**
```bash
cd e2e
npm install
npx playwright test
```

---

## Option 2: View Live Frontend

- **Hosted Frontend (Vercel):** https://api-shield-pro-iota.vercel.app

> **Note:** Phase 6 deployment instructions (hosting the Java backend + PostgreSQL + Redis and setting `VITE_API_BASE_URL` on Vercel) are documented separately once backend hosting is configured.

---

## Project Structure

```text
.
├── backend/              # Java 21 + Spring Boot 3.3.5 + Spring Cloud Gateway + Flyway + Redis Lua + JUnit 5 tests
├── frontend/             # React 18 + TypeScript + Tailwind CSS Control Plane + Vitest suite + Nginx proxy & Vercel config
├── e2e/                  # Playwright end-to-end browser test suite
├── upstream-mock/        # Lightweight Java 21 mock e-commerce backend service
├── local-runtime/        # Offline JDK-only fallback server & test suite
├── scripts/              # Windows helper scripts
├── diagrams/             # Architecture, DFD, ER, flowchart, and wireframe diagrams
├── .github/workflows/    # GitHub Actions CI pipeline
├── docker-compose.yml    # Full 5-service containerized local stack
├── render.yaml           # Render Blueprint configuration for optional cloud deployment
├── API_Shield_Pro_Project_Report.pdf
├── API_Shield_Pro_Project_Report.docx
├── .env.example
├── LICENSE
└── README.md
```

---

## License

This project is licensed under the **MIT License** — see the [LICENSE](LICENSE) file for details.
