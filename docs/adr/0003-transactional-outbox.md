# ADR 0003 — Transactional Outbox

- **Status:** Accepted

## Context

Lock/warn/unlock state changes must reliably produce side effects: an FCM command (a hint), an SMS
fallback, and audit/command logging. If we send FCM inside the database transaction and the
transaction rolls back, we have sent a command for a state that never committed (a "phantom
unlock/lock"). If we send after commit and the process crashes in between, the side effect is lost
(a silent no-op). Neither is acceptable for a financial control plane.

## Decision

Adopt the **transactional outbox pattern**:

- Introduce an **`outbox_events` table**.
- The domain **state change and the intent to send** (FCM/SMS) are written to `outbox_events`
  **in the same database transaction** as the state change. Commit is atomic.
- A **relay** process polls `outbox_events` and **publishes after commit**.
- The relay uses **retries with backoff**; exhausted events go to a **dead-letter** state for
  operator inspection/reprocessing.
- **FCM is never sent inside the DB transaction.**

Data shape (illustrative):

```
outbox_events(
  id, aggregate_type, aggregate_id, event_type,
  payload_json, status(PENDING/PUBLISHED/DEAD_LETTER),
  attempts, next_attempt_at, created_at, published_at, last_error
)
```

## Consequences

**Positive**
- **At-least-once** delivery: no lost side effects on crash between commit and send.
- No phantom commands: nothing is sent for uncommitted state.
- Ordering per aggregate is achievable by ordering on `created_at`/`id`.
- Dead-letter queue gives **operator visibility** and a reprocessing path.

**Negative / risks**
- **At-least-once means duplicates are possible**; consumers must be idempotent (the DPC already
  enforces `nonce` uniqueness for commands, and acknowledgements are idempotent).
- Adds a relay component and a table to operate; the relay must be monitored (lag, dead-letter
  depth) to avoid silent backlog.
- Slight latency between commit and publish; acceptable given heartbeat/lease is the reliable path
  and the payment-to-unlock target is well within the resulting budget.
