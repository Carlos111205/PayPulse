# paynow-mock

A tiny, **dependency-free** Node.js service that mimics the [Paynow](https://www.paynow.co.zw)
form-encoded protocol (`initiate` → `poll` → result-callback) with the exact
SHA-512 hash signing PayPulse verifies. It lets the whole payment → unlock flow
run locally and in CI without a real Paynow merchant account.

## Why the hash is identical

Paynow authenticates every message by concatenating the values of an ordered set
of fields, appending the **integration key**, and SHA-512 hashing the result to
upper-case hex. The mock implements this the same way the backend
`PaynowHash` does:

| Message            | Field order (then + integration key)                                          |
|--------------------|-------------------------------------------------------------------------------|
| Initiate request   | `id`, `reference`, `amount`, `additionalinfo`, `authemail`, `status`, `returnurl`, `resulturl` |
| Webhook / poll     | `reference`, `paynowreference`, `amount`, `status`, `pollurl`                 |

The verification compares digests with a constant-time comparison.

## Endpoints

| Method | Path | Purpose |
|--------|------|---------|
| `POST` | `/interface/initiatetransaction` | Paynow "initiate" — verifies the request hash, returns `status=ok`, `pollurl`, `browserurl` |
| `GET`  | `/poll/:token` | Paynow poll URL — returns `reference`, `paynowreference`, `amount`, `status`, `pollurl`, `hash` |
| `GET`  | `/browser/:token` | A small checkout page with **Pay / Fail / Cancel** buttons |
| `POST` | `/mock/pay` `{ "reference": "..." }` | Mark paid **and** fire the result callback to the merchant `resulturl` |
| `POST` | `/mock/fail` `{ "reference": "..." }` | Mark failed (fires callback) |
| `POST` | `/mock/cancel` `{ "reference": "..." }` | Mark cancelled (fires callback) |
| `GET`  | `/mock/txns` | Dump all transactions (useful for assertions) |
| `GET`  | `/mock/txn/:reference` | Dump one transaction |
| `GET`  | `/health` | Liveness probe |

## Configuration

| Env var | Default | Meaning |
|---------|---------|---------|
| `PORT` | `8090` | Listen port |
| `PAYNOW_INTEGRATION_ID` | `mock-integration-id` | Merchant integration id (echoed/validated) |
| `PAYNOW_INTEGRATION_KEY` | `mock-integration-key` | **Shared secret** used for hashing — must match the backend |
| `PUBLIC_URL` | `http://localhost:8090` | Base URL the backend uses to reach poll URLs |

## Run locally

```bash
# terminal 1 — the mock
cd tools/paynow-mock
PAYNOW_INTEGRATION_KEY=mock-integration-key node server.js

# point the backend at it (or via docker compose, where this is preset)
PAYNOW_USE_MOCK=true \
PAYNOW_MOCK_BASE_URL=http://localhost:8090 \
PAYNOW_INTEGRATION_ID=mock-integration-id \
PAYNOW_INTEGRATION_KEY=mock-integration-key \
  ./mvnw spring-boot:run
```

## End-to-end smoke test

```bash
# 1. start a payment from the backend (returns a poll_url and a reference)
# 2. tell the mock it was paid — this fires the signed result callback
curl -X POST http://localhost:8090/mock/pay \
     -H 'Content-Type: application/json' \
     -d '{"reference":"PP-8K39ZQ-1a2b3c4d"}'
```

The backend re-verifies the hash, polls `/poll/{token}`, credits the ledger,
applies the allocation waterfall and enqueues a signed `UNLOCK` (or
`PERMANENT_RELEASE`) command — the happy path completes well under the 10-second
webhook-to-unlock target.

## In Docker Compose

`docker/docker-compose.yml` builds this as the `paynow-mock` service and wires
the backend (`PAYNOW_MOCK_BASE_URL=http://paynow-mock:8090`) to it. The
integration key is shared via the `PAYNOW_INTEGRATION_KEY` env on both services.
