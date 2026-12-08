# PayPulse — Compliance & Customer Protection

> ⚠️ **This is NOT legal advice.** This document describes the *product behaviours and controls*
> PayPulse implements to support customer protection and regulatory readiness. Compliance with
> Zimbabwean and any other applicable law is the responsibility of the operating entity.
> **Legal review is required** before pilot launch, specifically in at least these areas:
>
> - **Cyber and Data Protection Act** (Zimbabwe) — lawful basis, consent, data-subject rights,
>   cross-border transfer, breach notification, registration of a data controller.
> - **Consumer-protection law** — fair contract terms, disclosure, notice before remote
>   restriction of a purchased device, dispute resolution.
> - **Microfinance / credit / hire-purchase rules** — licensing, interest/credit disclosures,
>   collections conduct, treatment of a locked device as collateral.
>
> Nothing here substitutes for a qualified Zimbabwean legal opinion.

The design goal: **a customer must never be trapped, misled, or denied a way to pay or call for
help.** Remote lock exists to protect financed hardware, not to coerce.

---

## 1. Customer protection & fairness

### 1.1 Informed consent at enrollment

- Consent is captured **at enrollment**, before any MDM control is active, and records:
  - **What the lock does** (that the device can be remotely restricted if instalments are
    overdue, and what restriction means in practice — data/telephony/usage impact).
  - **GPS use** (that location may be collected, when, and why).
  - **What data is retained** and for how long.
- Consent is stored with a **version + timestamp**, tied to the contract reference and device.
- Consent is **viewable in-app** (customer can re-read what they agreed to) and available to the
  agent at point of sale.

### 1.2 Never block emergency calls or the payment path

- **Emergency calls** are **never** blocked by any lock state.
- The **PayPulse payment path is never blocked** — a locked device can always reach the payment
  flow so the customer can settle and be released.
- Locking restricts non-essential usage; it must not sever the customer's ability to resolve the
  situation.

### 1.3 Notice before lock

- Reminders are sent at **T-3 days, T-1 day, and due day**.
- The device enters a **WARNING** state (visible, non-restrictive) before **LOCKED**.
- A **configurable minimum grace period** must elapse between warning and lock.
- **Extension / promise-to-pay** flow exists, with sensible limits (so it cannot be abused to
  avoid payment indefinitely).

### 1.4 Dispute handling

- A **"payment disputed / pending" flag** can be raised; while set, **locking is suspended**
  pending review.
- Customers can raise a **support ticket from within the app**.
- Dispute resolution is tracked and auditable.

### 1.5 Data minimisation

- **GPS only with consent**, and only with a **configurable retention** window.
- **PII access is audited** (who accessed what, when).
- A **deletion / anonymisation job** runs after contract completion + retention window.
- **Role-scoped visibility** — agents/back-office see only what their role requires.

### 1.6 Completion & permanent release

- On contract completion, PayPulse issues:
  - a **completion certificate**, and
  - a **verified permanent release**.
- After release there is **no residual MDM control**: state is `UNLOCKED_PERMANENT`, device admin
  is relinquished, and no further commands are sent.

---

## 2. Data protection mapping (product controls)

| Requirement (to be confirmed with counsel) | Product control | Where it lives |
| --- | --- | --- |
| Lawful basis & consent | Versioned, timestamped consent captured at enrollment; viewable in-app | Enrollment flow; SECURITY.md §1 row 11 |
| Data minimisation | GPS opt-in; configurable retention; role-scoped visibility | This doc §1.5 |
| Data-subject rights | Deletion/anonymisation job post-completion + retention | This doc §1.5 |
| Security of processing | Field-level encryption, signed URLs, least-privilege DB roles, no PII in logs | SECURITY.md §1 row 11 |
| Accountability | Audit trail of PII access and admin actions | SECURITY.md §1 row 10 |
| Breach readiness | Key rotation runbook; audit reports | SECURITY.md §1 rows 10–11 |

---

## 3. Consumer-protection behaviour checklist

- [ ] Lock behaviour, GPS use, and retention are disclosed and consented to before enrollment.
- [ ] Consent stored with version + timestamp; re-viewable in-app.
- [ ] Emergency calls never blocked in any state.
- [ ] Payment path never blocked in any state.
- [ ] T-3d / T-1d / due-day reminders implemented.
- [ ] Minimum grace period configurable and enforced before LOCKED.
- [ ] Extension / promise-to-pay available with limits.
- [ ] "Disputed/pending" flag suspends locking pending review.
- [ ] In-app support ticket creation works.
- [ ] Deletion/anonymisation job scheduled post-completion.
- [ ] Completion certificate + verified permanent release issued; no residual control.

---

## 4. Where legal review is required (Zimbabwe)

1. **Data controller registration & lawful basis** under the Cyber and Data Protection Act.
2. **Cross-border data transfer** rules, if any component or processor is outside Zimbabwe.
3. **Consumer-protection disclosure** wording for remote device restriction at point of sale.
4. **Microfinance / credit licensing** and interest/credit disclosure obligations.
5. **Collections conduct** rules and the legality/limits of device locking as a collection lever.
6. **Retention periods** that satisfy both AML/credit-record duties and data-minimisation duties.
