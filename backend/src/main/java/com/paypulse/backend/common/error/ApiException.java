package com.paypulse.backend.common.error;

import java.util.Map;

/**
 * Base runtime exception for expected, client-facing failures. Carries a
 * machine-readable {@link ErrorCode}, an optional detail message and optional
 * structured {@code properties} that are copied onto the RFC 7807 problem
 * response.
 */
public class ApiException extends RuntimeException {

    private final ErrorCode errorCode;
    private final Map<String, Object> properties;

    public ApiException(ErrorCode errorCode) {
        this(errorCode, errorCode == null ? null : errorCode.defaultTitle(), null);
    }

    public ApiException(ErrorCode errorCode, String detail) {
        this(errorCode, detail, null);
    }

    public ApiException(ErrorCode errorCode, String detail, Map<String, Object> properties) {
        super(detail);
        if (errorCode == null) {
            throw new IllegalArgumentException("errorCode must not be null");
        }
        this.errorCode = errorCode;
        this.properties = properties == null ? Map.of() : Map.copyOf(properties);
    }

    public ErrorCode errorCode() {
        return errorCode;
    }

    /** Additional structured properties, never {@code null}. */
    public Map<String, Object> properties() {
        return properties;
    }
}
