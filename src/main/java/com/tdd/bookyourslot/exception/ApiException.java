package com.tdd.bookyourslot.exception;

import lombok.Getter;
import org.springframework.http.HttpStatus;

/**
 * An error caused by the request, raised by the service layer with the HTTP status the client receives (4xx).
 * Its message is shown to the client as-is, so it must be user-friendly. Something that should never happen is not
 * an ApiException but an {@link IllegalStateException}: the client then gets a generic 500 and the log the details.
 */
@Getter
public class ApiException extends RuntimeException {

    private final HttpStatus status;

    private ApiException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public static ApiException badRequest(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, message);
    }

    public static ApiException unauthorized(String message) {
        return new ApiException(HttpStatus.UNAUTHORIZED, message);
    }

    public static ApiException notFound(String message) {
        return new ApiException(HttpStatus.NOT_FOUND, message);
    }

    public static ApiException conflict(String message) {
        return new ApiException(HttpStatus.CONFLICT, message);
    }
}
