# PayPulse — Architecture

> **Scope:** Production-grade Pay-As-You-Go (PAYG) smartphone financing + Mobile Device
> Management (MDM) lock platform for Zimbabwe (category: ZTE eGet / M-KOPA / Samsung Knox
> Guard). USD + ZiG (`ZIG` → ISO 4217 `ZWG`) ledgers, Paynow payments (EcoCash + InnBucks),
> low-end Android devices, patchy connectivity, frequent load-shedding.
> **Pilot target:** 1,000 devices.

This document is the authoritative architecture description. It is implemented by the code in
this repository; where code and this document disagree, the code wins and this document must be
corrected in the same pull request.

---

## 1. System context

PayPulse has three first-party clients, a backend, and a set of supporting services. All device
control is asserted through **signed, asymmetric** messages; there is no shared-secret HMAC
between server and device (see [ADR 0001](adr/0001-asymmetric-command-signing.md)).

```mermaid
flowchart TB
  subgraph People["People"]
    AGENT["Field Agent\n(device seller / collector)"]
    ADMIN["Backoffice Admin"]
    CUST["Customer\n(device owner)"]
  end

  subgraph Clients["First-party clients"]
    DPC["client_dpc_app\nFlutter + Native Kotlin DPC\ncom.paypulse.dpc"]
    MGR["agent_admin_app\nFlutter Android + Web\ncom.paypulse.manager"]
    SIM["tools/device-simulator\n(P10 Android devices)"]
  end

  subgraph Platform["PayPulse Platform"]
    API["Spring Boot 3.x backend\nJava 21, virtual threads\ncom.paypulse.backend"]
    DB[("PostgreSQL 16\npaypulse_core\nFlyway")]
    REDIS[("Redis 7\ncache / locks / rate limit")]
    MINIO[("MinIO\nS3-compatible\nKYC images")]
    FCM["Firebase Cloud Messaging\n(hint channel)"]
    PAYMOCK["tools/paynow-mock\n(local Paynow)"]
  end

  subgraph External["External services"]
    PAYNOW["Paynow\n(EcoCash, InnBucks)"]
    SMS["SMS gateway"]
  end

  AGENT -->|"Enroll / collect"| MGR
  ADMIN -->|"Policy, contracts"| MGR
  CUST -->|"Pay via app"| DPC

  MGR -->|"REST + JWT"| API
  DPC -->|"HTTPS: enroll, heartbeat,\nack, pay"| API
  SIM -->|"Same protocol as DPC"| API

  API --> DB
  API --> REDIS
  API --> MINIO
  API -->|"Data message (high priority)"| FCM
  FCM -.->|"push hint"| DPC
  FCM -.->|"push hint"| MGR
  API -->|"Express / mobile checkout"| PAYNOW
  PAYNOW -->|"Webhook + poll_url"| API
  API --> SMS

  PAYMOCK -.->|"dev only"| API
```

**Design principle:** FCM is a *hint*, never a dependency. The **heartbeat + signed policy
lease** path is the reliable control plane; a device that never receives push still enforces
correctly offline using its last lease and the TrustedClock.

---

## 2. Monorepo layout

```
PayPulse/
├── backend/                 # Spring Boot 3.x, Java 21, virtual threads (com.paypulse.backend)
├── client_dpc_app/          # Flutter + native Kotlin DPC (com.paypulse.dpc)
├── agent_admin_app/         # Flutter Android + Web (com.paypulse.manager)
├── tools/
│   ├── device-simulator/
│   └── paynow-mock/
├── docker/                  # compose services: postgres, redis, minio, backend, mock
├── docs/                    # this documentation set
├── .github/workflows/       # CI: lint, test, security scans
├── Makefile                 # make up | down | test | seed | e2e | lint
└── README.md
```

```mermaid
flowchart LR
  subgraph BE["backend/"]
    CTL["api (controllers)"]
    SVC["service (domain)"]
    DOM["domain\nLockStateMachine, Ledger,\nTrustedClock helpers"]
    REPO["repository (JPA)"]
    OUTBOX["outbox (relay)"]
    MIG["db/migration (Flyway)"]
    CTL --> SVC --> DOM
    SVC --> REPO
    SVC --> OUTBOX
    REPO --> MIG
  end
  subgraph DPC["client_dpc_app/"]
    FL["Flutter UI"]
    KDPC["Native Kotlin DPC\nDeviceAdminReceiver,\nKeystore, TrustedClock"]
    FL <--> KDPC
  end
  subgraph MGR["agent_admin_app/"]
    MFL["Flutter (Android + Web)"]
  end
  KDPC <-->|"REST/JSON + ECDSA"| CTL
  MFL <-->|"REST/JSON + JWT+"| CTL
```

---

## 3. Identifiers & canonical formats

| Identifier | Rule |
| --- | --- |
| Contract reference | `PP-` + 6 uppercase alphanumerics from an unambiguous alphabet (no `0`/`O`, no `1`/`I`) |
| DPC admin receiver | `com.paypulse.dpc.receiver.PayPulseDeviceAdminReceiver` |
| Backend base package | `com.paypulse.backend` |
| ZiG currency | enum value `ZIG`, mapped to ISO 4217 `ZWG` |
| Phone numbers | E.164, `+2637XXXXXXXX` |
| Zimbabwe national ID | regex + normaliser (whitespace/dash-insensitive, canonical form persisted) |
| IMEI | 15 digits, Luhn-validated |

---

## 4. Device identity & enrollment

Each device owns a **hardware-backed ECDSA P-256 keypair** generated inside the Android
Keystore (StrongBox where available). The private key is non-extractable; all server trust is
bound to `(IMEI, public key)`. There is no shared secret to steal.

**Provisioning.** A QR code carries a **single-use, short-TTL enrollment token** inside
`PROVISIONING_ADMIN_EXTRAS_BUNDLE`, bound to exactly one contract and one IMEI. The token is
consumed on first successful registration and invalidated server-side.

**Enrollment sequence:**

```mermaid
sequenceDiagram
  autonumber
  participant Agent as Agent (agent_admin_app)
  participant API as Backend
  participant DPC as DPC (client_dpc_app)
  participant KS as Android Keystore / StrongBox

  Agent->>API: POST /api/v1/enrollments (contract_ref, imei)
  API->>API: validate contract + IMEI (Luhn); generate enrollment token\n(single-use, short TTL, bound to contract_ref + imei)
  API-->>Agent: { enrollment_token, PROVISIONING_ADMIN_EXTRAS_BUNDLE }
  Agent->>DPC: Provision device (QR -> admin extras bundle)
  DPC->>KS: Generate ECDSA P-256 keypair (hardware-backed, non-extractable)
  KS-->>DPC: keyAlias
  DPC->>KS: request key attestation (attestation challenge = server-issued or CSRs)
  KS-->>DPC: attestation certificate chain
  DPC->>API: POST /api/v1/device/register\n(enrollment_token, imei, public_key, attestation_chain)
  API->>API: verify token (unused, unexpired, matches contract+imei)
  API->>API: verify attestation chain (root to Google hardware attestation roots),\ncheck verified boot state + key in secure hardware
  API->>API: store public_key, bind device_id; invalidate enrollment token
  API-->>DPC: { device_id, server_public_keys: {kid_current, kid_next} }
  Note over DPC,API: Device is now bound to IMEI AND a non-extractable key.
```

**Challenge–response device auth (steady state):**

```mermaid
sequenceDiagram
  autonumber
  participant DPC as DPC
  participant API as Backend

  DPC->>API: POST /api/v1/device/challenge (device_id)
  API-->>DPC: { challenge_nonce, expires_at }
  DPC->>DPC: sign challenge_nonce with hardware ECDSA key
  DPC->>API: POST /api/v1/device/token (device_id, challenge_nonce, signature)
  API->>API: verify signature against stored public_key; check nonce unused/expired
  API-->>DPC: device JWT (~1h, cnf = key thumbprint (RFC 7800), device_id)
  Note over DPC,API: Subsequent calls present the device JWT; cnf binds the token\nto the hardware key (proof-of-possession).
```

---

## 5. Server-signed commands & policy leases

**No shared-secret HMAC.** Every state payload and every FCM command is signed with
**asymmetric ECDSA P-256** and carries a `kid`. The DPC ships a **pinned set of server public
keys (current + next)** to support zero-downtime rotation. See
[ADR 0001](adr/0001-asymmetric-command-signing.md).

**Command envelope** (FCM *data* message, high priority):

```json
{
  "command_id": "c1f2...uuid",
  "device_id": "d9a1...uuid",
  "type": "LOCK | WARN | UNLOCK | SYNC | WIPE">
  ,
  "issued_at": 1735689600,
  "expires_at": 1735693200,
  "nonce": "base64url-32-bytes",
  "payload": { "...": "command-specific" },
  "kid": "pp-cmd-2026-01",
  "signature": "base64url(ECDSA-P256-SHA256)"
}
```

DPC enforces, **before acting**: (1) signature valid against a pinned `kid` key, (2) not expired,
(3) `device_id` matches, (4) `nonce` never seen before (replay window persisted). It then acks to
`POST /api/v1/device/commands/{id}/ack`.

**Policy lease** (returned by heartbeat, signed): lets the phone self-enforce fully offline.

```json
{
  "contract_reference": "PP-7K3M9Q",
  "lock_status": "ACTIVE | WARNING | LOCKED | UNLOCKED_PERMANENT",
  "warn_at": 1736294400,
  "lock_at": 1736380800,
  "lease_valid_until": 1736985600,
  "server_timestamp_epoch": 1735776000,
  "principal_balance": {"USD": "12.50", "ZWG": "0.00"},
  "installment_summary": [ {"due": 1736294400, "amount": "...", "paid": false} ],
  "nonce": "base64url-32-bytes",
  "kid": "pp-lease-2026-01",
  "signature": "base64url"
}
```

**Delivery & retry.** FCM is best-effort. Commands are persisted in `device_commands` and retried
with exponential backoff; SMS is a fallback hint for critical events. The heartbeat + lease is the
reliable path.

```mermaid
sequenceDiagram
  autonumber
  participant FCM as FCM
  participant DPC as DPC
  participant API as Backend
  participant DB as device_commands

  API->>DB: insert command (PENDING)
  API->>FCM: send data message (signed envelope)
  FCM-->>DPC: push (hint)
  DPC->>DPC: verify sig/expiry/device_id/nonce
  DPC->>DPC: apply command
  DPC->>API: POST /api/v1/device/commands/{id}/ack
  API->>DB: mark ACKED
  Note over API,DB: No ack within backoff window -> retry; exhausted -> DEAD_LETTER + SMS fallback
  DPC->>API: GET /api/v1/device/heartbeat (every ~15 min)
  API-->>DPC: signed policy lease (authoritative state)
  DPC->>DPC: re-anchor TrustedClock
```

---

## 6. Trusted time (clock-tamper-proof offline enforcement)

Offline lock enforcement is only meaningful if the device cannot simply change its clock. DPC
maintains a layered **TrustedClock** anchored in `EncryptedSharedPreferences` (Keystore-backed
master key). See [ADR 0002](adr/0002-trusted-time-offline-enforcement.md).

Anchor record:

```json
{ "server_epoch": 1735776000, "elapsedRealtime": 918273645,
  "boot_count": 412, "wall_clock": 1735776000 }
```

**Within the same boot** (monotonic, tamper-proof vs. wall clock):

```
trusted_now = anchor.server_epoch + (elapsedRealtime_now − anchor.elapsedRealtime)
```

**After reboot** (`elapsedRealtime` resets, so monotonic time is unavailable): use
`max(wall_clock_now, high_watermark)` with a **monotonic ratchet** — the trusted time never moves
backwards; the high-water mark only increases. Enforced **auto-time** is required.

- Backwards jump > 5 min, or forward drift beyond tolerance → **raise a tamper event** (reported to
  server on next contact).
- Re-anchor at next server contact (heartbeat/lease sets a fresh anchor).

---

## 7. Lock state machine

There is **exactly one authoritative implementation** of the lock state machine, in the backend:
`LockStateMachine` (class in `com.paypulse.backend.domain`). The DPC mirrors it only as a derived
enforcement view from the signed lease — it never invents transitions.

Columns on the contract/device record: `temporary_unlock_until`, `lock_reason`.

```mermaid
stateDiagram-v2
  [*] --> PENDING_PROVISIONING
  PENDING_PROVISIONING --> ACTIVE: enrolled + attestation verified
  ACTIVE --> WARNING: entered warn window (warn_at reached)
  WARNING --> LOCKED: lock_at reached and still unpaid
  WARNING --> ACTIVE: paid / promise-to-pay honored
  LOCKED --> ACTIVE: paid / temporary unlock granted
  ACTIVE --> ACTIVE: temporary_unlock_until set
  LOCKED --> UNLOCKED_PERMANENT: contract settled / completion certificate
  ACTIVE --> UNLOCKED_PERMANENT: contract settled
  UNLOCKED_PERMANENT --> [*]
```

Rules:

- Every transition is **audited**: an audit log row **and** a `device_command_logs` row are
  written.
- **Illegal transitions throw** and are logged (never silently ignored).
- `UNLOCKED_PERMANENT` is terminal; it issues a verified permanent MDM release and a completion
  certificate (see COMPLIANCE.md).
- The class carries **exhaustive unit tests** (all legal + illegal transitions).

---

## 8. Reliable side effects — transactional outbox

A state change and its intent-to-notify (FCM/SMS) are written **in the same DB transaction** to
`outbox_events`. A **relay** publishes **after commit** with retries and dead-lettering. **FCM is
never sent inside the DB transaction.** See [ADR 0003](adr/0003-transactional-outbox.md).

```mermaid
sequenceDiagram
  autonumber
  participant SVC as Domain service
  participant TX as DB transaction
  participant OB as outbox_events
  participant REL as Outbox relay
  participant FCM as FCM / SMS

  SVC->>TX: BEGIN
  SVC->>TX: mutate state (e.g., ACTIVE -> LOCKED)
  SVC->>OB: INSERT outbox_events (type=SEND_COMMAND, payload)
  SVC->>TX: COMMIT (atomic)
  REL->>OB: poll unpublished rows
  REL->>FCM: publish
  alt success
    REL->>OB: mark published
  else failure
    REL->>OB: increment attempts (backoff)
    REL->>OB: after max attempts -> DEAD_LETTER
  end
```

Guarantees: at-least-once delivery, no lost intents on crash between commit and send, ordering per
aggregate, and an operator-visible dead-letter queue.

---

## 9. Payments

Gateway abstraction decouples business logic from Paynow. Supported: **Paynow express / mobile
checkout** (covers **EcoCash** and **InnBucks**).

**Crediting rules (all mandatory):**

1. **Webhook hash verify** — SHA-512 over field values in order + integration key, uppercase hex,
   **constant-time compare**. See [ADR 0005](adr/0005-paynow-hash-and-poll-verification.md).
2. **Server-side poll** of `poll_url` **before crediting** (never trust the webhook alone).
3. **Idempotency** on `(gateway, gateway_reference)` — a duplicate webhook/poll credit is a no-op.
4. **One `@Transactional`** with a **pessimistic row lock** on the contract.
5. **Allocation waterfall**: oldest overdue → current due → prepayment credit.
6. **Currency rules** with a **rate snapshot** captured at time of payment (USD vs `ZIG`/`ZWG`).

**Target: webhook-to-unlock under 10 seconds.**

```mermaid
sequenceDiagram
  autonumber
  participant CUST as Customer (DPC / EcoCash)
  participant GW as Paynow
  participant API as Backend
  participant DB as Ledger (Postgres)
  participant OB as outbox_events

  CUST->>API: POST /api/v1/payments/initiate (contract, amount, currency)
  API->>GW: create payment (express/mobile)
  GW-->>API: { poll_url, gateway_reference, redirect }
  API-->>CUST: poll_url / redirect
  GW-->>API: webhook (status + hash)
  API->>API: verify SHA-512 hash (constant-time)
  API->>GW: GET poll_url (server-side authoritative status)
  GW-->>API: confirmed status + amount
  API->>DB: BEGIN; SELECT contract FOR UPDATE (pessimistic lock)
  API->>DB: idempotency check on (gateway, gateway_reference)
  API->>DB: append ledger entries; apply waterfall; rate snapshot
  API->>OB: INSERT outbox_events (type=UNLOCK / CONFIRM)
  API->>DB: COMMIT
  Note over API,OB: relay -> signed UNLOCK command -> DPC -> unlocks (target < 10s)
  API-->>CUST: receipt
```

---

## 10. Ledger

Append-only double-entry ledger. `principal_balance` must always equal the **ledger-derived
balance**; a reconciliation job enforces this. See
[ADR 0004](adr/0004-append-only-double-entry-ledger.md).

- `ledger_entries(account, direction, amount, currency, ...)` where `account ∈ {RECEIVABLE, CASH,
  DEPOSIT, LATE_FEE, ADJUSTMENT}` and `direction ∈ {DEBIT, CREDIT}`.
- Entries are immutable; corrections are new `ADJUSTMENT` entries.
- Balances are derived, never edited directly.

---

## 11. Offline self-enforcement (locked)

```mermaid
sequenceDiagram
  autonumber
  participant DPC as DPC
  participant TC as TrustedClock
  participant ADM as DeviceAdminReceiver
  participant API as Backend (when reachable)

  Note over DPC: Last lease held in memory + EncryptedSharedPreferences
  DPC->>TC: read trusted_now
  TC-->>DPC: trusted_now (anchor + elapsedRealtime / ratchet)
  DPC->>DPC: if trusted_now >= lock_at and lock_status != UNLOCKED_PERMANENT
  DPC->>ADM: enforce LOCK (overlay / block, keep emergency calls + payment path)
  DPC->>DPC: arm local deadline alarm (exact alarm + boot persistence)
  Note over DPC: Reachable path also re-arms after BOOT_COMPLETED
  DPC->>API: heartbeat when connectivity returns
  API-->>DPC: fresh signed lease (may release)
  DPC->>ADM: enforce new lock_status
```

Hard requirements: **exact-alarm** scheduling and **boot persistence** (`RECEIVE_BOOT_COMPLETED`)
so the deadline survives reboots and load-shedding.

---

## 12. Open decisions / ADR index

| ADR | Title | Status |
| --- | --- | --- |
| [0001](adr/0001-asymmetric-command-signing.md) | Asymmetric command signing (ECDSA P-256, `kid`, pinned current+next) | Accepted |
| [0002](adr/0002-trusted-time-offline-enforcement.md) | Trusted time / offline enforcement (anchor + ratchet) | Accepted |
| [0003](adr/0003-transactional-outbox.md) | Transactional outbox (post-commit relay, retries, dead-letter) | Accepted |
| [0004](adr/0004-append-only-double-entry-ledger.md) | Append-only double-entry ledger (derived balances, reconciliation) | Accepted |
| [0005](adr/0005-paynow-hash-and-poll-verification.md) | Paynow hash + poll verification (SHA-512, poll, idempotency) | Accepted |

**Open decisions (not yet ADR'd):**

- OEM/zero-touch/Knox roadmap to strengthen bootloader/RAM-flash resistance (see SECURITY.md).
- `make seed` / `make e2e` tooling breadth for 1,000-device load simulation.
- ZiG rate-source of record and snapshot cadence.
