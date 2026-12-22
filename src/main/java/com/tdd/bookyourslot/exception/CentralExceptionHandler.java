package com.tdd.bookyourslot.exception;

import com.tdd.bookyourslot.dto.HttpResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.TypeMismatchException;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.stream.Collectors;

import static java.time.LocalDateTime.now;
import static org.springframework.http.HttpStatus.*;

/**
 * Turns every exception from the controllers into the standard {@link HttpResponse} error body.
 *
 * <p>The {@code reason} is always safe to show a user: for client errors it explains what to fix, for
 * server errors it is generic. Exception details (class names, SQL, stack traces) go only to the log.
 */
@RestControllerAdvice
@Slf4j
public class CentralExceptionHandler extends ResponseEntityExceptionHandler {

    static final String GENERIC_ERROR_MESSAGE = "Something went wrong. Please try again.";
    static final String BAD_CREDENTIALS_MESSAGE = "Incorrect email or password.";
    static final String CONCURRENT_CHANGE_MESSAGE = "The booking is being processed by another user. Please try again.";
    static final String DATA_CONFLICT_MESSAGE = "This conflicts with existing data. Please check your input and try again.";
    static final String ACCESS_DENIED_MESSAGE = "You don't have enough permission.";

    /** Errors Spring MVC raises itself: unknown route, wrong method, unreadable body, wrong parameter type… */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception exception, Object body, HttpHeaders headers,
                                                             HttpStatusCode statusCode, WebRequest request) {
        HttpStatus status = HttpStatus.valueOf(statusCode.value());
        log.warn("Request failed with {}: {}", status.value(), exception.getMessage());
        return new ResponseEntity<>(error(status, clientMessage(exception, status)), headers, status);
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException exception, HttpHeaders headers,
                                                                  HttpStatusCode status, WebRequest request) {
        log.warn("Invalid request: {}", exception.getMessage());
        String fieldMessages = exception.getBindingResult().getFieldErrors().stream()
                .map(FieldError::getDefaultMessage)
                .collect(Collectors.joining(", "));
        return new ResponseEntity<>(error(BAD_REQUEST, fieldMessages), headers, BAD_REQUEST);
    }

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<Object> apiException(ApiException exception) {
        HttpStatus status = exception.getStatus();
        if (exception.isClientError()) {
            log.warn("apiException ({}): {}", status.value(), exception.getMessage());
            return new ResponseEntity<>(error(status, exception.getMessage()), status);
        }
        log.error("apiException ({}): {}", status.value(), exception.getMessage(), exception);
        return new ResponseEntity<>(error(status, GENERIC_ERROR_MESSAGE), status);
    }

    @ExceptionHandler(BadCredentialsException.class)
    public ResponseEntity<Object> badCredentialsException(BadCredentialsException exception) {
        // Same answer for an unknown email and a wrong password, so accounts cannot be discovered.
        log.warn("Login failed: {}", exception.getMessage());
        return new ResponseEntity<>(error(BAD_REQUEST, BAD_CREDENTIALS_MESSAGE), BAD_REQUEST);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<Object> accessDeniedException(AccessDeniedException exception) {
        log.warn("Access denied: {}", exception.getMessage());
        return new ResponseEntity<>(error(FORBIDDEN, ACCESS_DENIED_MESSAGE), FORBIDDEN);
    }

    /** A lock wait that ran out or a deadlock: the same data was being changed at the same moment. */
    @ExceptionHandler(ConcurrencyFailureException.class)
    public ResponseEntity<Object> handleLockTimeout(ConcurrencyFailureException exception) {
        log.warn("Concurrent change refused: {}", exception.getMessage());
        return new ResponseEntity<>(error(CONFLICT, CONCURRENT_CHANGE_MESSAGE), CONFLICT);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Object> dataIntegrityViolation(DataIntegrityViolationException exception) {
        log.warn("Constraint violation: {}", exception.getMostSpecificCause().getMessage());
        return new ResponseEntity<>(error(CONFLICT, DATA_CONFLICT_MESSAGE), CONFLICT);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Object> exception(Exception exception) {
        if (DatabaseUnavailable.isCauseOf(exception)) {
            log.warn("Database unavailable: {}", NestedExceptionUtils.getMostSpecificCause(exception).getMessage());
            return new ResponseEntity<>(error(SERVICE_UNAVAILABLE, DatabaseUnavailable.MESSAGE), SERVICE_UNAVAILABLE);
        }
        log.error("Unexpected error", exception);
        return new ResponseEntity<>(error(INTERNAL_SERVER_ERROR, GENERIC_ERROR_MESSAGE), INTERNAL_SERVER_ERROR);
    }

    private static String clientMessage(Exception exception, HttpStatus status) {
        if (status.is5xxServerError()) {
            return GENERIC_ERROR_MESSAGE;
        }
        if (exception instanceof TypeMismatchException mismatch && mismatch.getPropertyName() != null) {
            return "Invalid value for '" + mismatch.getPropertyName() + "'.";
        }
        if (exception instanceof HttpMessageNotReadableException) {
            return "The request body is missing or is not valid JSON.";
        }
        if (exception instanceof NoResourceFoundException) {
            return "The requested resource was not found.";
        }
        if (exception instanceof HttpRequestMethodNotSupportedException notSupported) {
            return "Method " + notSupported.getMethod() + " is not supported for this resource.";
        }
        if (exception instanceof HttpMediaTypeNotSupportedException) {
            return "Unsupported content type. Send application/json.";
        }
        if (exception instanceof MissingServletRequestParameterException missing) {
            return "Missing parameter '" + missing.getParameterName() + "'.";
        }
        return status.getReasonPhrase() + ".";
    }

    private static HttpResponse error(HttpStatus status, String reason) {
        return HttpResponse.builder()
                .timeStamp(now().toString())
                .httpStatus(status)
                .statusCode(status.value())
                .reason(reason)
                .build();
    }
}
