# PayPulse

Pay-As-You-Go (PAYG) smartphone financing and Mobile Device Management (MDM) lock platform for Zimbabwe (USD and ZiG / `ZWG` ledgers, Paynow EcoCash/InnBucks payments, offline-resilient Android DPC enforcement).

## Architecture & Repository Layout

- [`backend/`](backend/) — Spring Boot 3.4 modular monolith (`com.paypulse.backend`, Java 21, Flyway migrations, ShedLock, double-entry ledger, ECDSA P-256 command/lease signing, transactional outbox).
- [`client_dpc_app/`](client_dpc_app/) — Customer Android DPC app (Flutter UI + native Kotlin `DeviceAdminReceiver`, Android Keystore P-256 identity key, `TrustedClock` monotonic ratchet, exact-alarm offline enforcement, always-reachable payment & emergency call paths).
- [`agent_admin_app/`](agent_admin_app/) — Agent & Backoffice console (Flutter Android + Web: auth, contract provisioning + QR, fleet monitoring, device lock/grace/temporary-unlock/four-eyes release, payments, PAR/aging reports, outbox & reconciliation ops, audit trail).
- [`tools/paynow-mock/`](tools/paynow-mock/) — Local Paynow form-encoded gateway & webhook simulator (`:8090`).
- [`tools/device-simulator/`](tools/device-simulator/) — Dependency-free Node.js DPC protocol simulator for enrollment, signed heartbeats, lease/command verification, and clock-tamper testing.
- [`scripts/e2e.sh`](scripts/e2e.sh) — End-to-end lifecycle smoke test.
- [`docs/`](docs/) — Authoritative documentation ([ARCHITECTURE](docs/ARCHITECTURE.md), [SECURITY](docs/SECURITY.md), [COMPLIANCE](docs/COMPLIANCE.md), [PROGRESS](docs/PROGRESS.md), and ADRs `0001`–`0005`).

## Prerequisites

- **Java 21+** (uses Maven Wrapper `./mvnw` / `mvnw.cmd`)
- **PostgreSQL 16+** running locally (the backend's only external service; no Docker required)
- **Node.js 20+** (for `tools/paynow-mock`, `tools/device-simulator`, and `scripts/e2e.sh`)
- **Flutter SDK 3.x** (for `agent_admin_app` and `client_dpc_app`; Android SDK required for APK builds)

## Quickstart

1. **Copy environment template** (never commit `.env`):
   ```bash
   cp .env.example .env
   ```

2. **Create the local database** (creates the `paypulse` role plus the `paypulse_core` and `paypulse_test` databases; Flyway creates all tables/extensions on first start):
   ```bash
   PGADMIN_PASSWORD=<your postgres superuser password> make db-create
   ```

3. **Run the backend** (`dev` profile auto-applies Flyway migrations including `V90__seed_dev_data.sql` and initializes dev user passwords):
   ```bash
   make backend-run
   ```
   Seeded dev accounts (`dev` profile only, password `PayPulseDev123!`):
   - `admin@paypulse.dev` (`ADMIN`)
   - `agent1@paypulse.dev` (`FIELD_AGENT`)
   - `agent2@paypulse.dev` (`FIELD_AGENT`)

4. **Run the Paynow mock** (in a second terminal):
   ```bash
   node tools/paynow-mock/server.js
   ```

5. **Run the End-to-End smoke test**:
   ```bash
   make e2e
   ```

6. **Run the Flutter apps**:
   ```bash
   # Agent / Admin Console (Web)
   cd agent_admin_app && flutter run -d chrome

   # Customer DPC App (Android)
   cd client_dpc_app && flutter run
   ```

## Tests & Verification

```bash
# Backend unit tests + ArchUnit + PostgreSQL integration tests (needs local PostgreSQL)
make backend-test

# All tests (backend + Flutter analyze/test when Flutter is installed)
make test
```
