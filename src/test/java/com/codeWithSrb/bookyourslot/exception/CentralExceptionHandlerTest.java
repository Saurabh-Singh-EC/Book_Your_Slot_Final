package com.codeWithSrb.bookyourslot.exception;

import com.codeWithSrb.bookyourslot.model.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.PessimisticLockingFailureException;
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
        assertThat(body.getDeveloperMessage()).isEqualTo("Role not found");
    }

    @Test
    void concurrentChangesAreAConflictNotAServerError() {
        // Lock wait timeout or deadlock, and a failed pessimistic lock.
        assertThat(java.util.List.of(
                new CannotAcquireLockException("Lock wait timeout exceeded"),
                new PessimisticLockingFailureException("lock failed")))
                .allSatisfy(exception -> {
                    ResponseEntity<HttpResponse> response = handler.handleLockTimeout(exception);
                    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(response.getBody().getReason()).isEqualTo("The booking is being processed by another user. Please try again.");
                });
    }
}
