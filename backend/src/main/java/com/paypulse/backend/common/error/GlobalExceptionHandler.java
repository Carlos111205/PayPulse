package com.paypulse.backend.common.error;

import jakarta.persistence.EntityNotFoundException;
import jakarta.persistence.OptimisticLockException;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

/**
 * Translates exceptions thrown by controllers/services into RFC 7807
 * {@link ProblemDetail} responses.
 *
 * <p>Every response carries the {@code code} property (the {@link ErrorCode}
 * name) and, when available, the current {@code requestId} from the SLF4J MDC.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private static final String MDC_REQUEST_ID = "requestId";
    private static final String PROP_CODE = "code";
    private static final String PROP_REQUEST_ID = "requestId";
    private static final String PROP_FIELD_ERRORS = "fieldErrors";

    /** Expected, client-facing failures. */
    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ProblemDetail> handleApiException(ApiException ex) {
        ErrorCode code = ex.errorCode();
        ProblemDetail problem = problem(code, ex.getMessage(), HttpStatus.valueOf(code.httpStatusHint()));
        ex.properties().forEach(problem::setProperty);
        return ResponseEntity.status(code.httpStatusHint()).body(problem);
    }

    /** Field-level validation failures raised by our own code. */
    @ExceptionHandler(ValidationException.class)
    public ResponseEntity<ProblemDetail> handleValidationException(ValidationException ex) {
        ProblemDetail problem = problem(ErrorCode.VALIDATION_ERROR, ex.getMessage(), HttpStatus.BAD_REQUEST);
        problem.setProperty(PROP_FIELD_ERRORS, fieldErrorMap(ex.fieldErrors()));
        return ResponseEntity.badRequest().body(problem);
    }

    /** Domain/argument validation failures (e.g. invalid IMEI or currency). */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ProblemDetail> handleIllegalArgument(IllegalArgumentException ex) {
        return build(ErrorCode.VALIDATION_ERROR, ex.getMessage());
    }

    /** Bean-validation failures on {@code @RequestBody} arguments. */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ProblemDetail> handleMethodArgumentNotValid(MethodArgumentNotValidException ex) {
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        for (FieldError fe : ex.getBindingResult().getFieldErrors()) {
            fieldErrors.putIfAbsent(fe.getField(), fe.getDefaultMessage());
        }
        ProblemDetail problem = problem(ErrorCode.VALIDATION_ERROR, "Request validation failed", HttpStatus.BAD_REQUEST);
        problem.setProperty(PROP_FIELD_ERRORS, fieldErrors);
        return ResponseEntity.badRequest().body(problem);
    }

    /** Bean-validation failures on method parameters / path / query. */
    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ProblemDetail> handleConstraintViolation(ConstraintViolationException ex) {
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        for (ConstraintViolation<?> violation : ex.getConstraintViolations()) {
            fieldErrors.putIfAbsent(violation.getPropertyPath().toString(), violation.getMessage());
        }
        ProblemDetail problem = problem(ErrorCode.VALIDATION_ERROR, "Request validation failed", HttpStatus.BAD_REQUEST);
        problem.setProperty(PROP_FIELD_ERRORS, fieldErrors);
        return ResponseEntity.badRequest().body(problem);
    }

    /** Optimistic-locking collisions from JPA / Spring DAO. */
    @ExceptionHandler({OptimisticLockingFailureException.class, OptimisticLockException.class})
    public ResponseEntity<ProblemDetail> handleOptimisticLock(Exception ex) {
        return build(ErrorCode.CONFLICT, "The resource was modified concurrently; please retry");
    }

    /** Missing aggregates or absent lookups. */
    @ExceptionHandler({EntityNotFoundException.class, NoSuchElementException.class})
    public ResponseEntity<ProblemDetail> handleNotFound(RuntimeException ex) {
        String detail = ex.getMessage() != null ? ex.getMessage() : ErrorCode.NOT_FOUND.defaultTitle();
        return build(ErrorCode.NOT_FOUND, detail);
    }

    /** Authorisation failures. Rethrow authentication failures for the security entry point. */
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ProblemDetail> handleAccessDenied(AccessDeniedException ex) {
        return build(ErrorCode.FORBIDDEN, "Access denied");
    }

    /**
     * Authentication failures are owned by the Spring Security entry point
     * (which emits the challenge), so we deliberately rethrow them.
     */
    @ExceptionHandler(AuthenticationException.class)
    public void handleAuthenticationException(AuthenticationException ex) {
        throw ex;
    }

    /** Catch-all: log with the request id and never leak internals. */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> handleUnexpected(Exception ex) {
        log.error("Unhandled exception [requestId={}]", MDC.get(MDC_REQUEST_ID), ex);
        return build(ErrorCode.INTERNAL_ERROR, ErrorCode.INTERNAL_ERROR.defaultTitle());
    }

    private ResponseEntity<ProblemDetail> build(ErrorCode code, String detail) {
        HttpStatus status = HttpStatus.valueOf(code.httpStatusHint());
        return ResponseEntity.status(status).body(problem(code, detail, status));
    }

    private ProblemDetail problem(ErrorCode code, String detail, HttpStatus status) {
        String resolvedDetail = (detail != null && !detail.isBlank()) ? detail : code.defaultTitle();
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, resolvedDetail);
        problem.setTitle(code.defaultTitle());
        problem.setProperty(PROP_CODE, code.name());
        String requestId = MDC.get(MDC_REQUEST_ID);
        if (requestId != null && !requestId.isBlank()) {
            problem.setProperty(PROP_REQUEST_ID, requestId);
        }
        return problem;
    }

    private static Map<String, String> fieldErrorMap(List<ValidationException.FieldError> fieldErrors) {
        Map<String, String> map = new LinkedHashMap<>();
        for (ValidationException.FieldError fe : fieldErrors) {
            map.putIfAbsent(fe.field(), fe.message());
        }
        return map;
    }
}
