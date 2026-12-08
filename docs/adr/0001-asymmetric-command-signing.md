# ADR 0001 — Asymmetric Command Signing

- **Status:** Accepted

## Context

The device control plane (lock/warn/unlock commands and policy leases) fundamentally cannot rely
on a shared secret. A shared-secret HMAC key shipped in an APK can be extracted, and a single
compromised key compromises **every** device simultaneously. Devices are low-end Android hardware
in the field, often offline, and must trust control messages that arrive via FCM (a hint channel)
or via heartbeat (the reliable channel). We need device trust rooted in hardware, per-device, and
rotatable without bricking the fleet.

## Decision

Replace shared-secret HMAC with **asymmetric ECDSA P-256** signing:

- The **server signs** every state payload and every FCM command with an ECDSA P-256 key.
- Every signed envelope and lease carries a **`kid`** (key id) identifying the signing key.
- The **DPC ships a pinned set of server public keys — current and next** — enabling rotation.
- Devices authenticate to the server with their own **hardware-backed ECDSA P-256** keypair
  (Keystore/StrongBox, non-extractable); the server stores only the public key.
- Commands include `command_id`, `device_id`, `issued_at`, `expires_at`, `nonce`, `payload`,
  `kid`, `signature`; DPC verifies all of these before acting.
- **Key rotation uses a 12-month cycle with an overlap window**: the "next" key is pinned on
  devices at least one full release ahead of the cutover, so switching the signing `kid` never
  orphans a device that has not yet received an app update.

## Consequences

**Positive**
- No shared secret to extract; a single device key compromise does not affect other devices.
- Rotation is possible without a fleet-wide outage thanks to the current+next pin.
- `kid` in every envelope makes key provenance explicit and auditable.

**Negative / risks**
- Key distribution and the **rotation runbook are operationally critical**: pinning a wrong key,
  or removing a key before all devices received the "next" key, can cause devices to reject valid
  commands (fail-closed → over-locking) or accept stale keys.
- Attestation verification depends on Google hardware attestation roots; devices without
  secure hardware weaken the guarantee (documented as residual risk in SECURITY.md).
- Slightly larger messages than HMAC; negligible for these payload sizes.
