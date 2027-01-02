package com.syncdoc.backend.exception;

import com.syncdoc.backend.dto.ApiErrorResponse;
import com.syncdoc.backend.lock.LockConflictException;
import com.syncdoc.backend.service.ValidationAuditService;
import com.syncdoc.backend.validation.AstValidationException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private final ValidationAuditService auditService;

    public GlobalExceptionHandler(ValidationAuditService auditService) {
        this.auditService = auditService;
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiErrorResponse> handleValidation(
            MethodArgumentNotValidException ex,
            HttpServletRequest request
    ) {
        Map<String, String> errors = new LinkedHashMap<>();
        for (FieldError fieldError : ex.getBindingResult().getFieldErrors()) {
            errors.putIfAbsent(fieldError.getField(), fieldError.getDefaultMessage());
        }
        auditSafe("VALIDATION_FAILED", 400, request, "Request field validation failed");
        return build(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Request validation failed", request, errors, null);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiErrorResponse> handleConstraintViolation(
            ConstraintViolationException ex,
            HttpServletRequest request
    ) {
        Map<String, String> errors = new LinkedHashMap<>();
        ex.getConstraintViolations().forEach(v -> errors.putIfAbsent(v.getPropertyPath().toString(), v.getMessage()));
        auditSafe("CONSTRAINT_VIOLATION", 400, request, "Constraint violation on input");
        return build(HttpStatus.BAD_REQUEST, "CONSTRAINT_VIOLATION", "Invalid parameter value", request, errors, null);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiErrorResponse> handleUnreadable(
            HttpMessageNotReadableException ex,
            HttpServletRequest request
    ) {
        auditSafe("MALFORMED_JSON", 400, request, "Malformed JSON or invalid AST payload");
        return build(HttpStatus.BAD_REQUEST, "MALFORMED_JSON", "Malformed JSON or incompatible AST payload structure", request, null, null);
    }

    @ExceptionHandler(AstValidationException.class)
    public ResponseEntity<ApiErrorResponse> handleAstValidation(
            AstValidationException ex,
            HttpServletRequest request
    ) {
        auditSafe("AST_VALIDATION_FAILED", 400, request, ex.getMessage());
        return build(HttpStatus.BAD_REQUEST, "AST_VALIDATION_FAILED", ex.getMessage(), request, null, null);
    }
    @ExceptionHandler(MalformedAstException.class)
    public ResponseEntity<ApiErrorResponse> handleMalformedAst(
            MalformedAstException ex,
            HttpServletRequest request
    ) {
        List<String> violations = ex.getViolations();
        auditSafe("MALFORMED_AST", 400, request, ex.getMessage());
        return build(HttpStatus.BAD_REQUEST, "MALFORMED_AST", ex.getMessage(), request, null, violations);
    }

    @ExceptionHandler(PdfExportException.class)
    public ResponseEntity<ApiErrorResponse> handlePdfExport(
            PdfExportException ex,
            HttpServletRequest request
    ) {
        HttpStatus status = ex.getStatus();
        log.warn("PDF export failed [code={}, status={}] on {}: {}", ex.getCode(), status.value(), request.getRequestURI(), ex.getMessage());
        auditSafe(ex.getCode(), status.value(), request, ex.getMessage());
        return build(status, ex.getCode(), ex.getMessage(), request, null, null);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiErrorResponse> handleNoResource(
            NoResourceFoundException ex,
            HttpServletRequest request
    ) {
        return build(HttpStatus.NOT_FOUND, "NOT_FOUND", "Requested endpoint or resource was not found", request, null, null);
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<ApiErrorResponse> handleNotFound(
            ResourceNotFoundException ex,
            HttpServletRequest request
    ) {
        return build(HttpStatus.NOT_FOUND, "NOT_FOUND", ex.getMessage(), request, null, null);
    }

    @ExceptionHandler(LockConflictException.class)
    public ResponseEntity<ApiErrorResponse> handleLockConflict(
            LockConflictException ex,
            HttpServletRequest request
    ) {
        auditSafe("LOCK_CONFLICT", 409, request, ex.getMessage());
        return build(HttpStatus.CONFLICT, "LOCK_CONFLICT", ex.getMessage(), request, null, null);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiErrorResponse> handleDataIntegrity(
            DataIntegrityViolationException ex,
            HttpServletRequest request
    ) {
        log.warn("Data integrity violation on {}", request.getRequestURI());
        auditSafe("DATA_INTEGRITY_VIOLATION", 409, request, "Database constraint conflict");
        return build(HttpStatus.CONFLICT, "DATA_INTEGRITY_VIOLATION", "Operation conflicts with existing database constraints", request, null, null);
    }

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ApiErrorResponse> handleAuth(
            AuthenticationException ex,
            HttpServletRequest request
    ) {
        return build(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Authentication required or token invalid", request, null, null);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiErrorResponse> handleAccessDenied(
            AccessDeniedException ex,
            HttpServletRequest request
    ) {
        return build(HttpStatus.FORBIDDEN, "FORBIDDEN", "Access denied for requested resource", request, null, null);
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ApiErrorResponse> handleResponseStatus(
            ResponseStatusException ex,
            HttpServletRequest request
    ) {
        HttpStatus status = HttpStatus.resolve(ex.getStatusCode().value());
        if (status == null) {
            status = HttpStatus.INTERNAL_SERVER_ERROR;
        }
        String code = status.name();
        String message = ex.getReason() != null ? ex.getReason() : status.getReasonPhrase();
        if (status.is5xxServerError()) {
            log.error("Server status exception on {}: {}", request.getRequestURI(), message, ex);
        } else {
            log.warn("Request rejected [status={}] on {}: {}", status.value(), request.getRequestURI(), message);
        }
        auditSafe(code, status.value(), request, message);
        return build(status, code, message, request, null, null);
    }
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiErrorResponse> handleUnexpected(
            Exception ex,
            HttpServletRequest request
    ) {
        String correlationId = UUID.randomUUID().toString();
        log.error("Unhandled error [correlationId={}] on {}", correlationId, request.getRequestURI(), ex);
        auditSafe("INTERNAL_ERROR", 500, request, "correlationId=" + correlationId);
        return build(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Unexpected server error. Reference ID: " + correlationId, request, null, null);
    }

    private void auditSafe(String code, int status, HttpServletRequest request, String message) {
        try {
            auditService.recordFailure(
                    request.getHeader("X-Document-Id"),
                    request.getHeader("X-Block-Id"),
                    code,
                    status,
                    request.getRequestURI(),
                    message
            );
        } catch (Exception ignored) {
        }
    }

    private ResponseEntity<ApiErrorResponse> build(
            HttpStatus status,
            String code,
            String message,
            HttpServletRequest request,
            Map<String, String> fieldErrors,
            List<String> astErrors
    ) {
        ApiErrorResponse body = ApiErrorResponse.of(
                status.value(),
                status.getReasonPhrase(),
                code,
                message,
                request.getRequestURI(),
                fieldErrors,
                astErrors
        );
        return ResponseEntity.status(status).body(body);
    }
}
