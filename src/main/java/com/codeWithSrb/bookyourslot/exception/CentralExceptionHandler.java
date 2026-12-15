package com.codeWithSrb.bookyourslot.exception;

import com.codeWithSrb.bookyourslot.model.HttpResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.web.servlet.error.ErrorController;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.sql.SQLIntegrityConstraintViolationException;
import java.util.List;
import java.util.stream.Collectors;

import static java.time.LocalDateTime.now;
import static org.springframework.http.HttpStatus.*;

@RestControllerAdvice
@Slf4j
public class CentralExceptionHandler extends ResponseEntityExceptionHandler implements ErrorController {

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception exception, Object body, HttpHeaders headers, HttpStatusCode statusCode, WebRequest request) {
        log.error("handleExceptionInternal: " + exception.getMessage());
        exception.printStackTrace();
        return new ResponseEntity<>(HttpResponse.builder()
                        .timeStamp(now().toString())
                        .httpStatus(HttpStatus.resolve(statusCode.value()))
                        .statusCode(statusCode.value())
                        .reason(exception.getMessage())
                        .developerMessage(exception.getMessage())
                        .build(), statusCode);
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException exception, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        log.error("handleMethodArgumentNotValid: " + exception.getMessage());
        List<FieldError> fieldErrors = exception.getBindingResult().getFieldErrors();
        String fieldMessage = fieldErrors.stream().map(FieldError::getDefaultMessage).collect(Collectors.joining(", "));

        return new ResponseEntity<>(HttpResponse.builder()
                .timeStamp(now().toString())
                .httpStatus(HttpStatus.resolve(status.value()))
                .statusCode(status.value())
                .reason(fieldMessage)
                .developerMessage(exception.getMessage())
                .build(), status);
    }

    @ExceptionHandler(SQLIntegrityConstraintViolationException.class)
    public ResponseEntity<Object> sQLIntegrityConstraintViolationException(SQLIntegrityConstraintViolationException exception) {
        log.error("sQLIntegrityConstraintViolationException: " + exception.getMessage());
        return new ResponseEntity<>(HttpResponse.builder()
                .timeStamp(now().toString())
                .httpStatus(BAD_REQUEST)
                .statusCode(BAD_REQUEST.value())
                .reason(exception.getMessage().contains("Duplicate Entry") ? "Information already exists": exception.getMessage())
                .developerMessage(exception.getMessage())
                .build(), BAD_REQUEST);
    }

    @ExceptionHandler(UsernameNotFoundException.class)
    public ResponseEntity<Object> usernameNotFoundException(UsernameNotFoundException exception) {
        log.error("usernameNotFoundException: " + exception.getMessage());
        exception.printStackTrace();
        return new ResponseEntity<>(HttpResponse.builder()
                .timeStamp(now().toString())
                .httpStatus(NOT_FOUND)
                .statusCode(NOT_FOUND.value())
                .reason(exception.getMessage())
                .developerMessage(exception.getMessage())
                .build(), NOT_FOUND);
    }

    @ExceptionHandler(BadCredentialsException.class)
    public ResponseEntity<Object> badCredentialsException(BadCredentialsException exception) {
        log.error("badCredentialsException: " + exception.getMessage());
        return new ResponseEntity<>(HttpResponse.builder()
                .timeStamp(now().toString())
                .httpStatus(BAD_REQUEST)
                .statusCode(BAD_REQUEST.value())
                .reason("Bad Credential: Incorrect email or password.")
                .developerMessage(exception.getMessage())
                .build(), BAD_REQUEST);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<Object> accessDeniedException(AccessDeniedException exception) {
        log.error("accessDeniedException: " + exception.getMessage());
        return new ResponseEntity<>(HttpResponse.builder()
                .timeStamp(now().toString())
                .httpStatus(FORBIDDEN)
                .statusCode(FORBIDDEN.value())
                .reason("Access denied. You dont have access.")
                .developerMessage(exception.getMessage())
                .build(), FORBIDDEN);
    }

    /** A lock wait that ran out or a deadlock: the same data was being changed at the same moment. */
    @ExceptionHandler(ConcurrencyFailureException.class)
    public ResponseEntity<HttpResponse> handleLockTimeout(ConcurrencyFailureException ex) {
        log.warn("Concurrent change refused: {}", ex.getMessage());
        return new ResponseEntity<>(HttpResponse.builder()
                .timeStamp(now().toString())
                .httpStatus(CONFLICT)
                .statusCode(CONFLICT.value())
                .reason("The booking is being processed by another user. Please try again.")
                .developerMessage(ex.getMessage())
                .build(), CONFLICT);
    }

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<Object> apiException(ApiException exception) {
        HttpStatus status = exception.getStatus();
        if (exception.isClientError()) {
            log.warn("apiException ({}): {}", status.value(), exception.getMessage());
        } else {
            log.error("apiException ({}): {}", status.value(), exception.getMessage());
        }

        // Client errors carry a user-friendly message; internal errors stay generic so nothing leaks.
        String reason = exception.isClientError() ? exception.getMessage() : "Something went wrong. Please try again.";

        return new ResponseEntity<>(HttpResponse.builder()
                .timeStamp(now().toString())
                .httpStatus(status)
                .statusCode(status.value())
                .reason(reason)
                .developerMessage(exception.getMessage())
                .build(), status);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Object> exception(Exception exception) {
        log.error("exception: " + exception.getMessage());
        return new ResponseEntity<>(HttpResponse.builder()
                .timeStamp(now().toString())
                .httpStatus(INTERNAL_SERVER_ERROR)
                .statusCode(INTERNAL_SERVER_ERROR.value())
                .reason("Something went wrong. Please try again.")
                .developerMessage(exception.getMessage())
                .build(), INTERNAL_SERVER_ERROR);
    }
}
