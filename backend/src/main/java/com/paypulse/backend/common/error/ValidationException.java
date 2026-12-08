package com.paypulse.backend.common.error;

import java.util.List;
import java.util.Map;

/**
 * Signals request/model validation failure with per-field details. Always maps
 * to {@link ErrorCode#VALIDATION_ERROR}.
 */
public class ValidationException extends ApiException {

    /** A single field-level validation problem. */
    public record FieldError(String field, String message) {
    }

    private final List<FieldError> fieldErrors;

    public ValidationException(String detail, List<FieldError> fieldErrors) {
        super(ErrorCode.VALIDATION_ERROR, detail, Map.of());
        this.fieldErrors = fieldErrors == null ? List.of() : List.copyOf(fieldErrors);
    }

    public ValidationException(List<FieldError> fieldErrors) {
        this(ErrorCode.VALIDATION_ERROR.defaultTitle(), fieldErrors);
    }

    /** Field errors, never {@code null}. */
    public List<FieldError> fieldErrors() {
        return fieldErrors;
    }
}
