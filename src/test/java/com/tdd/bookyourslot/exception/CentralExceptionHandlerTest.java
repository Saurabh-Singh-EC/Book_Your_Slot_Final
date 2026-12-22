package com.tdd.bookyourslot.exception;

import com.tdd.bookyourslot.dto.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.InternalAuthenticationServiceException;
import org.springframework.transaction.CannotCreateTransactionException;

import java.sql.SQLIntegrityConstraintViolationException;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;

class CentralExceptionHandlerTest {

    private final CentralExceptionHandler handler = new CentralExceptionHandler();

    @Test
    void clientErrorReturnsItsStatusAndShowsTheMessage() {
        ResponseEntity<Object> response = handler.apiException(ApiException.conflict("Seat C7 is already booked."));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        HttpResponse body = (HttpResponse) response.getBody();
        assertThat(body.getStatusCode()).isEqualTo(409);
        assertThat(body.getReason()).isEqualTo("Seat C7 is already booked.");
    }

    @Test
    void notFoundAndBadRequestKeepTheirStatus() {
        assertThat(handler.apiException(ApiException.notFound("x")).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(handler.apiException(ApiException.badRequest("x")).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void internalErrorStaysGenericSoDetailsDoNotLeak() {
        ResponseEntity<Object> response = handler.apiException(new ApiException("Role not found"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        HttpResponse body = (HttpResponse) response.getBody();
        assertThat(body.getReason()).isEqualTo("Something went wrong. Please try again.");
        // The internal detail ("Role not found") stays in the log, never in the response.
        assertThat(body.toString()).doesNotContain("Role not found");
    }

    @Test
    void concurrentChangesAreAConflictNotAServerError() {
        // Lock wait timeout or deadlock, and a failed pessimistic lock.
        assertThat(List.of(
                new CannotAcquireLockException("Lock wait timeout exceeded"),
                new PessimisticLockingFailureException("lock failed")))
                .allSatisfy(exception -> {
                    ResponseEntity<Object> response = handler.handleLockTimeout(exception);
                    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(body(response).getReason()).isEqualTo("The booking is being processed by another user. Please try again.");
                });
    }

    @Test
    void duplicateDataIsAConflictWithoutDatabaseDetails() {
        ResponseEntity<Object> response = handler.dataIntegrityViolation(new DataIntegrityViolationException(
                "could not execute statement", new SQLIntegrityConstraintViolationException("Duplicate entry 'a@b.com' for key 'user_info.UK_email'")));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(body(response).getReason()).isEqualTo("This conflicts with existing data. Please check your input and try again.");
        assertThat(body(response).toString()).doesNotContain("Duplicate entry", "UK_email", "a@b.com");
    }

    @Test
    void wrongLoginHasOneClearMessage() {
        ResponseEntity<Object> response = handler.badCredentialsException(new BadCredentialsException("Bad credentials"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(body(response).getReason()).isEqualTo("Incorrect email or password.");
    }

    @Test
    void unexpectedErrorIsGenericWithoutInternals() {
        ResponseEntity<Object> response = handler.exception(new NullPointerException("Cannot invoke \"String.equals(Object)\" because \"newPassword\" is null"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(body(response).getReason()).isEqualTo("Something went wrong. Please try again.");
        assertThat(body(response).toString()).doesNotContain("newPassword", "String.equals");
    }

    @Test
    void unreachableDatabaseIs503AlsoWhenLoginWrapsTheError() {
        assertThat(List.<Exception>of(
                new CannotCreateTransactionException("Could not open JPA EntityManager for transaction"),
                new DataAccessResourceFailureException("Communications link failure"),
                new InternalAuthenticationServiceException("Login failed", new CannotCreateTransactionException("Connection refused"))))
                .allSatisfy(exception -> {
                    ResponseEntity<Object> response = handler.exception(exception);
                    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(body(response).getReason()).isEqualTo("The service is temporarily unavailable. Please try again shortly.");
                });
    }

    private static HttpResponse body(ResponseEntity<Object> response) {
        return (HttpResponse) response.getBody();
    }
}
