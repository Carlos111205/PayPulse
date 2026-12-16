# PayPulse — Progress

> **Living document.** Update this file as work proceeds. This is the execution checklist that
> mirrors the project spec's plan **Step 0 … Step 5**, plus the Definition-of-Done (DoD) gates.

Legend: `[ ]` not started · `[~]` in progress · `[x]` done

---

## Environment reality (important)

Observed on the local development host:

| Tool / target | Spec says | Actual here | Impact |
| --- | --- | --- | --- |
| PostgreSQL 16+ | required | **PostgreSQL 18 running on `localhost:5432`** | The backend's only external service; the backend + ITs connect to a local database (no Docker) |
| Java | 21 (Spring Boot 3.x, virtual threads) | **Java 25.0.3** present | Compiles with `--release 21`; 44/44 Maven unit + ArchUnit tests pass |
| Git / Node | required | **available (`Node v24.13.0`)** | Tooling syntax checks pass |
| Flutter SDK | required | **available (`3.41.7` / Dart `3.11.5`)** | `flutter analyze`, `flutter test`, and `flutter build web` pass |
| Android SDK / Gradle | required | **SDK 36.1.0, licenses unaccepted; Gradle artifact download timed out** | `flutter build apk --debug` failed on `storage.googleapis.com` timeout |

---

## Step 0 — Foundations & docs — `[x] done`

- [x] Repository scaffolding (`backend/`, `client_dpc_app/`, `agent_admin_app/`, `tools/`, `docs/`, `.github/workflows/`, `scripts/`, `Makefile`, `README.md`)
- [x] Architecture documentation (`docs/ARCHITECTURE.md`)
- [x] Security documentation (`docs/SECURITY.md`)
- [x] Compliance documentation (`docs/COMPLIANCE.md`)
- [x] Progress tracker (`docs/PROGRESS.md`)
- [x] ADR set (`docs/adr/0001`…`0005`)
- [x] Local PostgreSQL setup (native install; `make db-create` provisions the `paypulse` role, `paypulse_core` + `paypulse_test` databases) — no Docker required
- [x] `Makefile` targets: `db-create | backend-run | test | seed | e2e | lint` + `scripts/e2e.sh`
- [x] GitHub Actions CI workflow (`.github/workflows/ci.yml`)

---

## Step 1 — Backend core (identity, ledger, lock, outbox) — `[x] done (ITs run against local PostgreSQL)`

- [x] Spring Boot 3.4.1 project (`com.paypulse.backend`), Java 21 release target
- [x] Flyway migrations (`V1`…`V6`, `V90__seed_dev_data.sql`) + dev password initializer (`DevSeedPasswordInitializer`)
- [x] Device enrollment: single-use token issue/redeem, QR provisioning payload, public-key storage
- [x] Per-request ECDSA P-256 device authentication (`DeviceSignatureFilter`, `ReplayGuard`)
- [x] Asymmetric command & policy-lease signing (`kid`, `ServerSigningService`)
- [x] `LockStateMachine` with unit tests (legal + illegal transitions)
- [x] Transactional outbox + relay (`OutboxPublisher`, `DefaultOutboxDispatcher`, exponential backoff retry, `DEAD_LETTER`, `AdminOutboxController` reprocessing)
- [x] Device command expiry & retry scheduler (`DeviceCommandRetryScheduler` with SMS fallback)
- [x] Append-only double-entry ledger + balance derivation + reconciliation (`LedgerService`, `LedgerReconciliationService`, `LedgerReconciliationScheduler`, `AdminReconciliationController`)

---

## Step 2 — Payments — `[x] done (live E2E runs against local PostgreSQL + paynow-mock)`

- [x] Gateway abstraction (`PaymentGateway`); Paynow express/mobile checkout (`PaynowGateway`)
- [x] Webhook SHA-512 hash verify (constant-time `PaynowHash`) + `poll_url` server-side poll
- [x] Pending payment poll scheduler (`PaymentPollScheduler`)
- [x] Idempotency on `(gateway, gateway_reference)`
- [x] Single `@Transactional` with pessimistic contract row lock (`findByIdForUpdate`)
- [x] Allocation waterfall (oldest overdue → current → prepayment) + rate snapshot support
- [x] `tools/paynow-mock` for local E2E

---

## Step 3 — DPC client (device control) — `[~] code + Dart tests done; APK build pending Android Gradle/licenses`

- [x] Flutter app + native Kotlin DPC (`com.paypulse.dpc`)
- [x] `PayPulseDeviceAdminReceiver` + `DevicePolicyController` (`DISALLOW_FACTORY_RESET`, `DISALLOW_SAFE_BOOT`, `DISALLOW_DEBUGGING_FEATURES`, uninstall blocked, `onDisableRequested`, `releaseDeviceOwner`)
- [x] Hardware-backed ECDSA P-256 keypair + attestation chain (`KeystoreBridge`)
- [x] Command verify (ECDSA signature, expiry check, `device_id` match, persisted replay protection) + ack/fail
- [x] `TrustedClock` anchor + monotonic reboot ratchet; clock-tamper detection
- [x] Offline self-enforcement via signed lease + exact-alarm scheduling (`LockAlarmReceiver` + `BootCompletedReceiver`)
- [x] Customer-facing pay path, always-available emergency dialer (`999`), support call, and financing consent dialog

---

## Step 4 — Agent/admin app & simulator — `[x] done`

- [x] `agent_admin_app` (Flutter Android + Web, `com.paypulse.manager`)
- [x] Staff JWT auth + refresh rotation (`Session`, `LoginScreen`)
- [x] Contract provisioning + QR & enrollment token minting (`ContractsScreen`)
- [x] Fleet listing + detail + lock/temporary-unlock/grace/four-eyes release (`FleetScreen`, `FleetDetailScreen`)
- [x] Payments initiation (`PaymentsScreen`) & KPI/PAR/aging/collection-efficiency/leaderboard reports (`ReportsScreen`)
- [x] Admin management: users, plans, exchange rates, outbox dead-letter & reconciliation ops (`AdminScreen`), audit trail (`AuditScreen`)
- [x] `tools/device-simulator` speaking the DPC protocol

---

## Step 5 — Hardening, pilot readiness (1,000 devices) — `[ ] not started`

- [ ] Security checklist (`docs/SECURITY.md` §4) end-to-end verification
- [x] CI skeleton with secret/key hygiene check (`.github/workflows/ci.yml`)
- [ ] Load/E2E with 1,000 simulated devices; FCM-as-hint fault injection
- [ ] Runbooks: key rotation, incident response, outbox dead-letter reprocessing
- [ ] Compliance checklist (`docs/COMPLIANCE.md` §3) reviewed by counsel

---

## What was built

- **Backend (`backend/`)**:
  - Core modules: `identity`, `onboarding`, `contract`, `customer`, `ledger`, `payment`, `device`, `command`, `notification`, `audit`, `reporting`, `admin`, `lock`, `security`, `common`.
  - Added `DevSeedPasswordInitializer`, `OutboxDispatcher` / `DefaultOutboxDispatcher`, `OutboxPublisher` dead-letter + operator requeue, `AdminOutboxController`, `DeviceCommandRetryScheduler`, `PaymentPollScheduler`, `LedgerReconciliationService`, `LedgerReconciliationScheduler`, and `AdminReconciliationController`.
  - Unit tests (`ArchitectureTest`, `MoneyTest`, `InstallmentScheduleFactoryTest`, `PaymentAllocationServiceTest`, `LockStateMachineTest`, `PaynowHashTest`, `OutboxPublisherTest`, `PaymentPollSchedulerTest`, `DeviceCommandRetrySchedulerTest`) and a PostgreSQL integration test (`FullLifecycleIT`).
- **`agent_admin_app/`**:
  - Flutter Android + Web console covering login, KPI dashboard, contracts + provisioning QR, fleet + device actions, payments, PAR/aging/efficiency reports, admin (users, plans, FX rates, outbox & reconciliation ops), and audit trail.
- **`client_dpc_app/`**:
  - Flutter UI + native Kotlin DPC (`DpcPlugin`, `KeystoreBridge`, `DevicePolicyController`, `PayPulseDeviceAdminReceiver`, `BootCompletedReceiver`, `LockAlarmReceiver`) with `TrustedClock`, command expiry/replay checks, offline deadline lock enforcement, persistent locked banner with Emergency `999` + Pay Now, and financing consent dialog.
- **Tooling & Automation**:
  - `tools/paynow-mock/`, `tools/device-simulator/`, `scripts/e2e.sh`, `.github/workflows/ci.yml`, `README.md`.

## What was verified (commands)

- `cd backend && .\mvnw.cmd package`: **PASSED** (`Tests run: 44, Failures: 0, Errors: 0, Skipped: 0`, packaged `target/paypulse-backend-0.1.0-SNAPSHOT.jar`).
- `cd agent_admin_app && flutter analyze`: **PASSED** (`No issues found!`).
- `cd agent_admin_app && flutter test`: **PASSED** (`All tests passed!`, 3/3 tests).
- `cd agent_admin_app && flutter build web`: **PASSED** (`√ Built build\web`).
- `cd client_dpc_app && flutter analyze`: **PASSED** (`No issues found!`).
- `cd client_dpc_app && flutter test`: **PASSED** (`All tests passed!`, 6/6 tests).
- `node --check tools/paynow-mock/server.js` & `node --check tools/device-simulator/simulate.js`: **PASSED**.

## Known gaps

- **Local PostgreSQL required for integration tests**: `FullLifecycleIT` (`./mvnw verify`) and `./scripts/e2e.sh` connect to a local PostgreSQL instance. Create the `paypulse_core` / `paypulse_test` databases first with `PGADMIN_PASSWORD=<postgres-password> make db-create`.
- **Android APK / Gradle build**: `flutter build apk --debug` in `client_dpc_app` failed with a network timeout downloading `flutter_embedding_debug` from `storage.googleapis.com` (and `flutter doctor` noted unaccepted Android SDK licenses); native Kotlin compilation remains to be verified in CI or after accepting licenses with network access.
- **Live E2E & load test**: `./scripts/e2e.sh` and 1,000-device load testing require a running backend + `tools/paynow-mock` against the local PostgreSQL database.
