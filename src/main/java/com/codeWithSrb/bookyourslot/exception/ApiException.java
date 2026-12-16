package com.codeWithSrb.bookyourslot.exception;

import lombok.Getter;
import org.springframework.http.HttpStatus;

/**
 * Business error raised by the service layer, carrying the HTTP status the client should receive.
 *
 * <p>Use the factory methods ({@link #badRequest}, {@link #unauthorized}, {@link #notFound}, {@link #conflict}) for errors caused by
 * the request: their message is shown to the client as-is, so it must be user-friendly.
 * The plain constructors mean an internal error (500): the client sees only a generic message.
 */
@Getter
public class ApiException extends RuntimeException {

    private final HttpStatus status;

    public ApiException() {
        this(HttpStatus.INTERNAL_SERVER_ERROR, null);
    }

    public ApiException(String message) {
        this(HttpStatus.INTERNAL_SERVER_ERROR, message);
    }

    public ApiException(String message, Throwable cause) {
        super(message, cause);
        this.status = HttpStatus.INTERNAL_SERVER_ERROR;
    }

    public ApiException(Throwable cause) {
        super(cause);
        this.status = HttpStatus.INTERNAL_SERVER_ERROR;
    }

    public ApiException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    /** The request is invalid (e.g. passwords do not match). */
    public static ApiException badRequest(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, message);
    }

    /** The caller is not (or no longer) authenticated, e.g. an expired session. */
    public static ApiException unauthorized(String message) {
        return new ApiException(HttpStatus.UNAUTHORIZED, message);
    }

    /** The requested resource does not exist, or the caller may not see it. */
    public static ApiException notFound(String message) {
        return new ApiException(HttpStatus.NOT_FOUND, message);
    }

    /** The request clashes with the current state (e.g. a slot or seat is already taken). */
    public static ApiException conflict(String message) {
        return new ApiException(HttpStatus.CONFLICT, message);
    }

    /** True when the error was caused by the client's request (4xx), so its message is safe to show. */
    public boolean isClientError() {
        return status.is4xxClientError();
    }
}
