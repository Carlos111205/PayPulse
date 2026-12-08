# device-simulator

A dependency-free Node.js CLI that behaves like an **enrolled phone**, so the
whole PayPulse backend can be exercised without a physical DPC device. It speaks
the exact production protocol.

## What it does

- Generates a hardware-style **ECDSA P-256** keypair and exports the public key
  as PEM (X.509 SPKI) — the same format the DPC submits at enrollment.
- **Enrolls** by redeeming a single-use token (`POST /api/v1/enrollment/redeem`).
- Signs every `/api/v1/device/**` request with the canonical string the server
  verifies:

  ```
  METHOD "\n" requestURI "\n" queryString "\n" timestamp "\n" nonce "\n" base64(sha256(body))
  ```

  carried in `X-Device-Id`, `X-Device-Timestamp`, `X-Device-Nonce`,
  `X-Device-Signature`.
- **Verifies** the server-signed policy lease and every command envelope against
  the **pinned** server public key (fetched from `GET /api/v1/public/keys` or a
  PEM file you pin with `--server-key`), then **acks** the command.
- Simulates **offline** and **clock-tamper** to prove the defences work.

## Usage

```bash
cd tools/device-simulator

# 1. ask an agent/admin to mint an enrollment token for a contract
#    POST /api/v1/enrollment/tokens  { "contractId": "<uuid>" }  ->  { "token": "..." }

# 2. enroll (generates the keypair, redeems the token, verifies + saves state)
node simulate.js enroll --token <enrollment-token> --imei 860000000000001

# 3. heartbeat — returns the signed lease, verifies it, verifies + acks commands
node simulate.js heartbeat

# 4. read the current lease only (read-only, no telemetry)
node simulate.js state

# 5. continuous loop (auto-verify + auto-ack), every 15s, forever
node simulate.js run --interval 15

# resilience demos
node simulate.js heartbeat --offline          # no network: lease still enforces locally
node simulate.js heartbeat --clock-skew 400    # >300s skew -> server rejects (401)

# customer-initiated payment from the device
node simulate.js pay 50.00 --msisdn +263771234567
```

## Commands

| Command | Purpose |
|---------|---------|
| `enroll --token <t> [--imei <imei>]` | Redeem a token, generate keys, save state |
| `keys` | Fetch + cache the server public keys (`/api/v1/public/keys`) |
| `heartbeat [--battery N] [--clock-skew S] [--offline]` | Post telemetry, verify lease, ack commands |
| `state` | `GET /api/v1/device/state` (read-only lease) |
| `ack <commandId>` / `fail <commandId>` | Acknowledge / fail a command |
| `events <TYPE>` | Report a device event (e.g. `CLOCK_TAMPER`, `SIM_CHANGED`) |
| `pay <amount> [--msisdn <msisdn>]` | Initiate a mobile-money payment |
| `run [--interval S] [--count N] [--no-ack]` | Heartbeat loop |
| `verify-lease` | Re-verify the stored lease signature |
| `show` | Print the stored state (private key redacted) |

**Options:** `--base-url <url>` (default `http://localhost:8080`), `--state <file>`
(default `.device-state.json`), `--server-key <pem-file>` (strict pinning).

## Where state lives

State (device id, keys, contract ref, cached server keys, last lease) is written
to `tools/device-simulator/.device-state.json`, which is git-ignored.

## Verifying the defence, not just the happy path

```text
heartbeat --clock-skew 400   -> HTTP 401 "Stale device timestamp"
heartbeat --offline          -> no request; the signed lease + local lock_at still enforce
(any command) with a forged signature -> "signature INVALID"
```
