# ADR 0002 — Trusted Time & Offline Enforcement

- **Status:** Accepted

## Context

Offline lock enforcement is only meaningful if the device cannot trivially defeat it by changing
its clock. PayPulse must enforce deadlines while a device is offline (patchy connectivity, frequent
load-shedding), but the device wall clock is user-settable. Android's `elapsedRealtime` is
monotonic but resets on reboot. We need a design that is tamper-resistant within a boot, monotonic
across reboots, and re-anchorable whenever the device reaches the server.

## Decision

Implement a layered **TrustedClock** anchored in `EncryptedSharedPreferences` (Keystore-backed
master key). The anchor stores:

```json
{ "server_epoch": 1735776000, "elapsedRealtime": 918273645,
  "boot_count": 412, "wall_clock": 1735776000 }
```

- **Same boot:** `trusted_now = anchor.server_epoch + (elapsedRealtime_now − anchor.elapsedRealtime)`.
  This is immune to wall-clock changes.
- **After reboot** (`elapsedRealtime` resets, `boot_count` from `Settings.Global.BOOT_COUNT`
  changes): use `max(wall_clock_now, high_watermark)` with a **monotonic ratchet** — trusted time
  never moves backwards; the high-water mark only increases.
- **Enforced auto-time** is required (user cannot disable automatic time).
- **Tamper detection:** a backwards jump greater than 5 minutes, or drift beyond tolerance, raises
  a **tamper event** reported to the server at next contact.
- **Re-anchor** at the next server contact (heartbeat/lease carries `server_timestamp_epoch`).

Default, server-tunable parameters:

| Parameter | Default | Notes |
| --- | --- | --- |
| Heartbeat interval | **15 min** | server-tunable |
| `lease_valid_until` (lease validity) | **7 days** | how long a lease remains authoritative offline |
| Max offline warning threshold | **5 days** | warn/flag when a device has been offline beyond this |

The same design lets the phone **self-enforce** the deadline from the last signed lease: when
`trusted_now >= lock_at` and the contract is not `UNLOCKED_PERMANENT`, the DPC enforces its locked
view offline, using an **exact alarm** for the deadline plus **boot persistence** so enforcement
survives reboot and power loss.

## Consequences

**Positive**
- Offline enforcement cannot be defeated by simply changing the device clock.
- Monotonic ratchet survives reboots without trusting the wall clock.
- Server re-anchoring corrects drift whenever connectivity returns.

**Negative / risks**
- **Carrier time spoofing** (fake NITZ/cellular time) is out of scope; the server re-anchor is the
  backstop, and a device may briefly hold a skewed view until it reconnects.
- Requires **exact-alarm** permission and boot-persistence plumbing; if OEM battery optimisation
  blocks the alarm, enforcement weakens until the next heartbeat.
- Ratchet can make a device "ahead" if the wall clock was far in the future at boot; re-anchor
  corrects it but can cause a transient early lock — mitigated by drift tolerance.
