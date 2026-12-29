package com.tdd.bookyourslot.exception;

import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.http.ProblemDetail;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.InternalAuthenticationServiceException;
import org.springframework.transaction.CannotCreateTransactionException;

import java.sql.SQLIntegrityConstraintViolationException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CentralExceptionHandlerTest {

    private final CentralExceptionHandler handler = new CentralExceptionHandler();

    @Test
    void clientErrorReturnsItsStatusAndShowsTheMessage() {
        ProblemDetail response = handler.apiException(ApiException.conflict("Seat C7 is already booked."));

        assertThat(response.getStatus()).isEqualTo(409);
        assertThat(response.getTitle()).isEqualTo("Conflict");
        assertThat(response.getDetail()).isEqualTo("Seat C7 is already booked.");
    }

    @Test
    void notFoundAndBadRequestKeepTheirStatus() {
        assertThat(handler.apiException(ApiException.notFound("x")).getStatus()).isEqualTo(404);
        assertThat(handler.apiException(ApiException.badRequest("x")).getStatus()).isEqualTo(400);
    }

    @Test
    void somethingThatShouldNeverHappenIsAGeneric500() {
        ProblemDetail response = handler.exception(new IllegalStateException("Role not found"));

        assertThat(response.getStatus()).isEqualTo(500);
        assertThat(response.getDetail()).isEqualTo("Something went wrong. Please try again.");
        // The internal detail ("Role not found") stays in the log, never in the response.
        assertThat(response.toString()).doesNotContain("Role not found");
    }

    @Test
    void concurrentChangesAreAConflictNotAServerError() {
        // Lock wait timeout or deadlock, and a failed pessimistic lock.
        assertThat(List.of(
                new CannotAcquireLockException("Lock wait timeout exceeded"),
                new PessimisticLockingFailureException("lock failed")))
                .allSatisfy(exception -> {
                    ProblemDetail response = handler.handleLockTimeout(exception);
                    assertThat(response.getStatus()).isEqualTo(409);
                    assertThat(response.getDetail()).isEqualTo("Someone else is changing the same data right now. Please try again.");
                });
    }

    @Test
    void duplicateDataIsAConflictWithoutDatabaseDetails() {
        ProblemDetail response = handler.dataIntegrityViolation(new DataIntegrityViolationException(
                "could not execute statement", new SQLIntegrityConstraintViolationException("Duplicate entry 'a@b.com' for key 'user_info.UK_email'")));

        assertThat(response.getStatus()).isEqualTo(409);
        assertThat(response.getDetail()).isEqualTo("This conflicts with existing data. Please check your input and try again.");
        assertThat(response.toString()).doesNotContain("Duplicate entry", "UK_email", "a@b.com");
    }

    @Test
    void wrongLoginHasOneClearMessage() {
        ProblemDetail response = handler.badCredentialsException(new BadCredentialsException("Bad credentials"));

        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(response.getDetail()).isEqualTo("Incorrect email or password.");
    }

    @Test
    void unexpectedErrorIsGenericWithoutInternals() {
        ProblemDetail response = handler.exception(new NullPointerException("Cannot invoke \"String.equals(Object)\" because \"newPassword\" is null"));

        assertThat(response.getStatus()).isEqualTo(500);
        assertThat(response.getDetail()).isEqualTo("Something went wrong. Please try again.");
        assertThat(response.toString()).doesNotContain("newPassword", "String.equals");
    }

    @Test
    void unreachableDatabaseIs503AlsoWhenLoginWrapsTheError() {
        assertThat(List.<Exception>of(
                new CannotCreateTransactionException("Could not open JPA EntityManager for transaction"),
                new DataAccessResourceFailureException("Communications link failure"),
                new InternalAuthenticationServiceException("Login failed", new CannotCreateTransactionException("Connection refused"))))
                .allSatisfy(exception -> {
                    ProblemDetail response = handler.exception(exception);
                    assertThat(response.getStatus()).isEqualTo(503);
                    assertThat(response.getDetail()).isEqualTo("The service is temporarily unavailable. Please try again shortly.");
                });
    }
}
