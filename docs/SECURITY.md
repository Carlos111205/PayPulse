# PayPulse — Security

This document is the security threat model and control catalogue for PayPulse. It is written
**honestly**: every control lists what it *does not* stop. Where a class of attack cannot be
prevented by a Device Policy Controller (DPC), that limitation is stated plainly rather than
glossed over.

> **Threat model in one line:** motivated customers and organised resellers attempt to *escape
> control* (unlock/flash/reset/forge), while external attackers attempt to *forge payments* or
> *steal data*. We defend the control plane with asymmetric signatures, hardware-bound keys, and
> trusted time; we defend money with server-side verification; and we defend data with
> least-privilege and encryption.

---

## 1. Attacker personas & mitigations

| # | Attacker persona | Attack | Mitigation | Residual risk / note |
| --- | --- | --- | --- | --- |
| 1 | Customer seeking free device | **Factory reset from Settings** | `DISALLOW_FACTORY_RESET` device-admin policy; FRP policy armed; DPC is Device Owner | Recovery-mode wipe is **OEM-dependent** — a DPC cannot universally block it via recovery; mitigated only in combination with device-owner FRP and OEM support. |
| 2 | Technical customer | **Safe boot / ADB / dev options** | `DISALLOW_SAFE_BOOT`; `DISALLOW_DEBUGGING_FEATURES`; DPC reports any toggle change as a security **event** to the server | A determined user may still reach recovery; toggles are detected and reported but detection is not prevention. |
| 3 | Customer | **Date/time tampering** to skip offline deadline | Enforced **auto-time**; `TrustedClock` anchor + monotonic ratchet (see ARCHITECTURE §6, ADR 0002); backwards jump > 5 min or drift raises a **tamper event** | **Carrier time spoofing** (e.g. a fake NITZ/cellular time source) is out of scope; we rely on server re-anchoring. |
| 4 | Customer | **Airplane mode / no data** to avoid lock | Signed **policy lease** with `lease_valid_until`; local **deadline alarm** (exact alarm + boot persistence) enforces offline | Requires exact-alarm permission and boot persistence to work; without them, enforcement weakens. |
| 5 | Thief / reseller | **SIM swap / theft** | ICCID **hash-change event** raised; optional **lock-on-SIM-change** policy (off by default) | Off by default to avoid false locks on legit SIM changes; enabling it risks customer friction. |
| 6 | Customer | **Uninstall DPC / remove admin** | Uninstall **blocked**; `onDisableRequested` hook surfaces a clear message; admin cannot be removed while DPC is **Device Owner** | While Device Owner, removal is `N/A`; after any DPC failure the guarantee depends on device state. |
| 7 | Network attacker | **Forged unlock via MITM**, copied APK, or **replay** | **Asymmetric ECDSA P-256** signatures; per-command **nonce** (replay window); `expires_at`; server key **pinning**; **hardware-bound** device key | Pin **rotation** must be operated correctly — a botched rotation can brick trust; documented in ADR 0001. |
| 8 | Power user | **Bootloader unlock / custom ROM flashing** | **Cannot be prevented by a DPC.** Detect unusual boot states (verified-boot state, attestation mismatch) and report | Pair with **OEM / Samsung Knox / Android zero-touch** roadmap for hardware-rooted assurance. Plainly: a DPC is not a hardware root of trust. |
| 9 | Fraudster | **Fake payment webhook** | SHA-512 **hash verification** (constant-time); **server-side poll** of `poll_url` before crediting; **idempotency** on `(gateway, gateway_reference)`; Paynow **integration key secrecy** | If the integration key leaks, webhooks can be forged — key secrecy and rotation are critical; server-side poll is the backstop. |
| 10 | Insider | **Abuse of privileges** (unauthorised unlock, float manipulation) | **RBAC**, **four-eyes** on sensitive actions, full **audit trail**, per-agent **float limits**, periodic **audit report** | Insider abuse is reduced, not eliminated; periodic review and separation of duties are the practical controls. |
| 11 | External / insider | **Data breach** (PII, KYC images) | **Field-level encryption**, **signed URLs** for object access, **least-privilege DB roles**, **no PII in logs**; key rotation runbook | Retention and eventual deletion (COMPLIANCE.md) reduce blast radius over time; encryption-at-rest does not stop a fully compromised application key. |

---

## 2. Controls in depth (where to read more)

- **Asymmetric command signing** — ARCHITECTURE §5, [ADR 0001](adr/0001-asymmetric-command-signing.md).
- **Trusted time** — ARCHITECTURE §6, [ADR 0002](adr/0002-trusted-time-offline-enforcement.md).
- **Payment verification** — ARCHITECTURE §9, [ADR 0005](adr/0005-paynow-hash-and-poll-verification.md).
- **Reliable side effects** — ARCHITECTURE §8, [ADR 0003](adr/0003-transactional-outbox.md).
- **Ledger integrity** — ARCHITECTURE §10, [ADR 0004](adr/0004-append-only-double-entry-ledger.md).

---

## 3. Dependency & secret scanning (CI)

CI (`.github/workflows/`) must run:

- **Java:** `OWASP Dependency-Check` on the backend; `mvn versions:display-dependency-updates`
  for visibility into outdated dependencies.
- **Flutter/Dart:** `flutter pub outdated` on `client_dpc_app` and `agent_admin_app`.
- **Containers:** image scanning for `docker/` services (Postgres, Redis, MinIO, backend).
- **Secret scanning:** a secret scanner across the repo **and** commit history (fail the build on
  any detected credential). No secrets in the repo, ever; CI secrets come from the CI secret store.

---

## 4. Security checklist

**Command & device trust**
- [ ] Every state payload and FCM command is signed (ECDSA P-256) with a `kid`.
- [ ] DPC verifies signature, `expires_at`, `device_id`, and nonce uniqueness before acting.
- [ ] DPC pins server public keys (current **and** next) for rotation.
- [ ] Device keys are hardware-backed (Keystore/StrongBox) and **non-extractable**.
- [ ] Attestation chain verified server-side before first trust.

**Time**
- [ ] Enforced auto-time; TrustedClock anchor + monotonic ratchet in place.
- [ ] Backwards jump > 5 min / drift raises a tamper event reported to server.

**Device administration**
- [ ] `DISALLOW_FACTORY_RESET`, `DISALLOW_SAFE_BOOT`, `DISALLOW_DEBUGGING_FEATURES` set.
- [ ] DPC is Device Owner; uninstall blocked; `onDisableRequested` implemented.
- [ ] Toggle changes reported as events.

**Money**
- [ ] Paynow webhook hash verified constant-time (SHA-512).
- [ ] `poll_url` polled server-side before crediting.
- [ ] Idempotency on `(gateway, gateway_reference)`.
- [ ] Pessimistic row lock on contract; allocation waterfall applied; rate snapshot stored.

**Data**
- [ ] Field-level encryption for PII/KYC; signed URLs; least-privilege DB roles.
- [ ] No PII in logs; PII access audited.
- [ ] Key rotation runbook exists and is exercised.

**Process**
- [ ] Dependency scanning + secret scanning gate the CI build.
- [ ] RBAC + four-eyes on sensitive admin actions; per-agent float limits.
- [ ] Periodic audit report generated and reviewed.
