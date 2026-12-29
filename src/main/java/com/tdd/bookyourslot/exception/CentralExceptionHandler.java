package com.tdd.bookyourslot.exception;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.TypeMismatchException;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.List;
import java.util.stream.Collectors;

import static org.springframework.http.HttpStatus.*;

/**
 * Turns every exception from the controllers into a standard RFC 9457 problem ({@code application/problem+json}).
 *
 * <p>The {@code detail} is always safe to show a user: for client errors it explains what to fix, for
 * server errors it is generic. Exception details (class names, SQL, stack traces) go only to the log.
 */
@RestControllerAdvice
@Slf4j
public class CentralExceptionHandler extends ResponseEntityExceptionHandler {

    static final String GENERIC_ERROR_MESSAGE = "Something went wrong. Please try again.";
    static final String BAD_CREDENTIALS_MESSAGE = "Incorrect email or password.";
    static final String CONCURRENT_CHANGE_MESSAGE = "Someone else is changing the same data right now. Please try again.";
    static final String DATA_CONFLICT_MESSAGE = "This conflicts with existing data. Please check your input and try again.";
    static final String ACCESS_DENIED_MESSAGE = "You don't have enough permission.";
    static final String EMAIL_NOT_VERIFIED_MESSAGE =
            "Please confirm your email address first, using the link we sent you. You can ask for a new link.";

    /** A validation error for one request field, listed in the problem's {@code errors} so a form can show it. */
    public record FieldMessage(String field, String message) {
    }

    /**
     * Errors Spring MVC raises itself (unknown route, wrong method, unreadable body, wrong parameter type…): Spring's
     * problem keeps its status and headers (e.g. Allow), only the detail is replaced by a message safe to show.
     */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception exception, Object body, HttpHeaders headers,
                                                             HttpStatusCode statusCode, WebRequest request) {
        HttpStatus status = HttpStatus.valueOf(statusCode.value());
        // A JSON parser's message quotes the broken part of the body, which may be a password: only its type.
        String reason = exception instanceof HttpMessageNotReadableException ? "unreadable body" : exception.getMessage();
        log.warn("Request failed with {}: {}", status.value(), reason);
        return new ResponseEntity<>(ProblemDetail.forStatusAndDetail(status, clientMessage(exception, status)), headers, status);
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException exception, HttpHeaders headers,
                                                                  HttpStatusCode status, WebRequest request) {
        List<FieldMessage> errors = exception.getBindingResult().getFieldErrors().stream()
                .map(error -> new FieldMessage(error.getField(), error.getDefaultMessage()))
                .toList();
        // Which fields failed and why, never the rejected values: they can be passwords.
        log.warn("Invalid request: {}", errors.stream().map(e -> e.field() + ": " + e.message()).toList());
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(BAD_REQUEST,
                errors.stream().map(FieldMessage::message).collect(Collectors.joining(", ")));
        problem.setProperty("errors", errors);
        return new ResponseEntity<>(problem, headers, BAD_REQUEST);
    }

    @ExceptionHandler(ApiException.class)
    public ProblemDetail apiException(ApiException exception) {
        log.warn("apiException ({}): {}", exception.getStatus().value(), exception.getMessage());
        return ProblemDetail.forStatusAndDetail(exception.getStatus(), exception.getMessage());
    }

    @ExceptionHandler(BadCredentialsException.class)
    public ProblemDetail badCredentialsException(BadCredentialsException exception) {
        // Same answer for an unknown email and a wrong password, so accounts cannot be discovered.
        log.warn("Login failed: {}", exception.getMessage());
        return ProblemDetail.forStatusAndDetail(BAD_REQUEST, BAD_CREDENTIALS_MESSAGE);
    }

    /** The password was right, but the account may not log in yet: its email address is not verified. */
    @ExceptionHandler(DisabledException.class)
    public ProblemDetail disabledException(DisabledException exception) {
        log.warn("Login refused: {}", exception.getMessage());
        return ProblemDetail.forStatusAndDetail(FORBIDDEN, EMAIL_NOT_VERIFIED_MESSAGE);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ProblemDetail accessDeniedException(AccessDeniedException exception) {
        log.warn("Access denied: {}", exception.getMessage());
        return ProblemDetail.forStatusAndDetail(FORBIDDEN, ACCESS_DENIED_MESSAGE);
    }

    /** A lock wait that ran out or a deadlock: the same data was being changed at the same moment. */
    @ExceptionHandler(ConcurrencyFailureException.class)
    public ProblemDetail handleLockTimeout(ConcurrencyFailureException exception) {
        log.warn("Concurrent change refused: {}", exception.getMessage());
        return ProblemDetail.forStatusAndDetail(CONFLICT, CONCURRENT_CHANGE_MESSAGE);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ProblemDetail dataIntegrityViolation(DataIntegrityViolationException exception) {
        log.warn("Constraint violation: {}", exception.getMostSpecificCause().getMessage());
        return ProblemDetail.forStatusAndDetail(CONFLICT, DATA_CONFLICT_MESSAGE);
    }

    @ExceptionHandler(Exception.class)
    public ProblemDetail exception(Exception exception) {
        if (DatabaseUnavailable.isCauseOf(exception)) {
            log.warn("Database unavailable: {}", NestedExceptionUtils.getMostSpecificCause(exception).getMessage());
            return ProblemDetail.forStatusAndDetail(SERVICE_UNAVAILABLE, DatabaseUnavailable.MESSAGE);
        }
        log.error("Unexpected error", exception);
        return ProblemDetail.forStatusAndDetail(INTERNAL_SERVER_ERROR, GENERIC_ERROR_MESSAGE);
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
}
