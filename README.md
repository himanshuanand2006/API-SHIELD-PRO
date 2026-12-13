# API Shield Pro — Intelligent API Gateway & Distributed Traffic Protection Platform

**API Shield Pro** is an API Gateway and distributed traffic-protection platform built with **Java 21, Spring Boot 3.3, Spring Cloud Gateway, Spring Security, Redis (Lua atomic rate limiting), PostgreSQL (Flyway), React 18, TypeScript, Tailwind CSS, and Docker Compose**.

It demonstrates API request monitoring, Token Bucket and Sliding Window rate limiting, SHA-256 API key authentication, CIDR/IP allow-and-block rules, brute-force temporary IP bans, security audit logging, and real-time analytics.

---

## Choose How You Want to Use This Project

1. **[Option 1: Clone / Download & Run Locally](#option-1-clone--download--run-locally)** — Run the full Docker Compose stack (`Spring Cloud Gateway + Redis + PostgreSQL + React + Upstream Mock`) or the zero-dependency JDK runtime on your machine.
2. **[Option 2: View & Test Online (Live Website)](#option-2-view--test-online-live-website)** — Open the deployed web console directly in your browser without installing anything.

---

## Option 1: Clone / Download & Run Locally

### Download or Clone the Repository

**Using Git:**
```bash
git clone https://github.com/himanshuanand2006/API-SHIELD-PRO.git
cd API-SHIELD-PRO
```

**Or Download ZIP:**
Click **Code -> Download ZIP** on GitHub, extract the archive, and open a terminal inside the extracted project folder.

---

### Method A: Run Full Microservice Stack with Docker Compose (Recommended)

Requires **Docker Desktop** (with WSL 2 enabled on Windows) or Docker Engine + Compose v2:

```bash
docker compose up --build
```

Once all 5 containers report healthy (`apishield-postgres`, `apishield-redis`, `apishield-upstream`, `apishield-gateway`, `apishield-frontend`):

| Service | Local URL | Purpose |
|---|---|---|
| **React Control Plane Console** | http://localhost:5173 | Interactive dashboard, traffic tester, policies, API keys, IP rules, logs |
| **Spring Cloud Gateway** | http://localhost:8080 | API gateway enforcing IP checks, `X-API-Key` auth, and Redis Lua limits |
| **Gateway Health Check** | http://localhost:8080/actuator/health | Spring Boot Actuator health endpoint |
| **Mock E-Commerce Upstream** | http://localhost:8081 | Simulated `/api/products`, `/api/orders`, `/api/payments`, `/api/auth` services |
| **PostgreSQL 16** | `localhost:5432` | Persistent config & audit logs (`apishield` / `apishield_dev_pass`) |
| **Redis 7.2** | `localhost:6379` | Distributed rate-limit counters, API key cache, temporary IP bans |

**Quick Gateway CLI Tests (`Demo API Key: asp_live_demo_ecommerce_key_2026`):**
```bash
# Valid request -> 200 OK with X-RateLimit-Remaining header
curl -i -H "X-API-Key: asp_live_demo_ecommerce_key_2026" http://localhost:8080/api/products

# Missing/invalid key -> 401 Unauthorized
curl -i http://localhost:8080/api/products
```

---

### Method B: Run Zero-Dependency Local Java Runtime (Windows, JDK 21+ Only)

No Docker, Maven, or Node.js required:

```powershell
# 1. Run automated unit & live HTTP integration tests (38 assertions)
.\scripts\run-tests.cmd

# 2. Start the standalone local server + embedded dashboard
.\scripts\run-local.cmd
```

Then open http://localhost:8080/ in your browser.

---

### Run Backend Unit Tests Directly with Maven

```bash
cd backend
mvn test
```

---

## Option 2: View & Test Online (Live Website)

- **Live Web Console (Vercel):** https://api-shield-pro-himanshu-5856.vercel.app
- **Live Web Console (GitHub Pages):** https://himanshuanand2006.github.io/API-SHIELD-PRO/ *(deployed from `main` by `.github/workflows/ci-and-pages.yml` when GitHub Pages is enabled)*

### What You Can Test on the Live Website
- **Live Gateway Traffic Tester:** Send normal requests (`200 OK`), burst traffic (`25x` to trigger `429 Too Many Requests`), and simulated brute-force probes (`12x` invalid keys to trigger `403 Forbidden` auto-ban), or click **Reset Demo State**.
- **Rate-Limit Policies:** Create and inspect `TOKEN_BUCKET` and `SLIDING_WINDOW` policies.
- **API Keys:** Issue new `asp_live_*` credentials and revoke existing keys.
- **IP Allow / Block Rules:** Configure CIDR ranges (`203.0.113.0/24`) and host rules.
- **Security Audit Events:** Inspect real-time security logs and telemetry metrics.

> **Architecture Note on Static Hosting:** When hosted statically (e.g., GitHub Pages or Vercel) without `VITE_API_BASE_URL` pointing to a remote backend, the React console automatically switches into **Interactive Web Sandbox** mode so every dashboard feature works offline/client-side without requiring a paid cloud database or Redis cluster. When paired with Docker Compose or a hosted gateway (`VITE_API_BASE_URL`), it automatically switches to **Live Gateway Backend** mode.

---

## Project Structure & Academic Report Deliverables

```text
.
├── backend/              # Java 21 + Spring Boot 3.3 + Spring Cloud Gateway + Flyway + Redis Lua + JUnit 5 tests
├── frontend/             # React 18 + TypeScript + Tailwind CSS Control Plane + Nginx & Vercel config
├── upstream-mock/        # Lightweight Java 21 mock e-commerce backend service
├── local-runtime/        # Zero-dependency JDK-only runtime & automated HTTP test suite
├── scripts/              # Windows .cmd and .ps1 helper scripts
├── diagrams/             # High-resolution PNG & SVG architecture, DFD, ER, flowchart, and wireframe diagrams
├── .github/workflows/    # GitHub Actions CI (Maven + Local tests + Frontend build + GitHub Pages deploy)
├── docker-compose.yml    # Full 5-service containerized deployment definition
├── render.yaml           # Render Blueprint configuration for optional cloud deployment
├── API_Shield_Pro_Project_Report.pdf
├── API_Shield_Pro_Project_Report.docx
├── LICENSE
└── README.md
```

---

## License

This project is licensed under the **MIT License** — see the [LICENSE](LICENSE) file for details.
