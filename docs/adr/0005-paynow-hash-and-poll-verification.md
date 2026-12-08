# ADR 0005 — Paynow Hash & Poll Verification

- **Status:** Accepted

## Context

Payments arrive via **Paynow** (covering **EcoCash** and **InnBucks**). Paynow notifies the
backend by webhook. A webhook alone is untrustworthy: it can be forged, replayed, or delivered out
of order, and network/timing issues mean the webhook may be stale or duplicated. Crediting a
contract — which may **unlock a device** — on the basis of an unverified webhook would be a direct
financial and control loss. The target is **webhook-to-unlock under 10 seconds** without
sacrificing verification.

## Decision

Enforce, in this order, three mandatory checks before crediting:

1. **Hash verification.**
   - Compute **SHA-512** over the Paynow field values **concatenated in the specified order**
     together with the **integration key**.
   - Compare using **uppercase hex** encoding.
   - Use a **constant-time compare** to avoid timing side channels.
2. **Server-side poll — never trust the webhook alone.**
   - Perform a **server-side poll of `poll_url`** (the authoritative gateway status) and require
     the polled status/amount to confirm before crediting.
3. **Idempotency.**
   - Enforce idempotency on the tuple **`(gateway, gateway_reference)`** so duplicate webhooks or
     repeated polls result in **exactly one** credit.

Supporting controls (see ARCHITECTURE §9):

- One **`@Transactional`** with a **pessimistic row lock** on the contract.
- **Allocation waterfall**: oldest overdue → current due → prepayment credit.
- **Rate snapshot** stored with the posting (USD / `ZIG`).
- **Paynow integration key secrecy** is a first-class requirement (treated as a secret, rotated).

## Consequences

**Positive**
- Forged or tampered webhooks are rejected (hash + constant-time compare).
- Replays/duplicates cannot double-credit (idempotency + server-side poll).
- Authoritative status comes from the gateway, not from the caller.

**Negative / risks**
- **Integration key leakage** would allow hash-valid forgeries; the server-side poll is the
  backstop and key secrecy/rotation is mandatory (SECURITY.md row 9).
- The extra poll adds latency; it must be tuned (and cached carefully without weakening
  verification) to meet the **< 10 s** webhook-to-unlock target.
- Hash computation depends on Paynow's **exact field ordering**; a gateway-side change to ordering
  would break verification — covered by integration tests against `tools/paynow-mock`.
