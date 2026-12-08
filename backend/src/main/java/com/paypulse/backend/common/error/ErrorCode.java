package com.paypulse.backend.common.error;

/**
 * Machine-readable error codes surfaced to API clients.
 *
 * <p>Each code carries a coarse HTTP status hint and a human-readable default
 * title. The {@linkplain #name() enum name} is the stable contract clients
 * switch on; the HTTP status is only a hint and may be refined by the
 * {@link GlobalExceptionHandler}.
 */
public enum ErrorCode {

    VALIDATION_ERROR(400, "Validation error"),
    NOT_FOUND(404, "Not found"),
    CONFLICT(409, "Conflict"),
    UNAUTHORIZED(401, "Unauthorized"),
    FORBIDDEN(403, "Forbidden"),
    RATE_LIMITED(429, "Too many requests"),
    IDEMPOTENCY_KEY_REQUIRED(400, "Idempotency key required"),
    IDEMPOTENCY_CONFLICT(409, "Idempotency conflict"),
    BUSINESS_RULE_VIOLATION(422, "Business rule violation"),
    ILLEGAL_STATE_TRANSITION(409, "Illegal state transition"),
    PAYMENT_VERIFICATION_FAILED(402, "Payment verification failed"),
    SIGNATURE_INVALID(401, "Signature invalid"),
    TOKEN_EXPIRED(401, "Token expired"),
    TOKEN_INVALID(401, "Token invalid"),
    DEVICE_NOT_ENROLLED(403, "Device not enrolled"),
    IMEI_BLACKLISTED(403, "IMEI blacklisted"),
    DUPLICATE_IMEI(409, "Duplicate IMEI"),
    INTERNAL_ERROR(500, "Internal error");

    private final int httpStatusHint;
    private final String defaultTitle;

    ErrorCode(int httpStatusHint, String defaultTitle) {
        this.httpStatusHint = httpStatusHint;
        this.defaultTitle = defaultTitle;
    }

    /** Coarse HTTP status hint (e.g. 400, 404, 409). */
    public int httpStatusHint() {
        return httpStatusHint;
    }

    /** Human-readable default title used in RFC 7807 problem responses. */
    public String defaultTitle() {
        return defaultTitle;
    }
}
