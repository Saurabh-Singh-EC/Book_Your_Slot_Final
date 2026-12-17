package com.tdd.bookyourslot.security;

import com.auth0.jwt.exceptions.JWTVerificationException;
import com.tdd.bookyourslot.dto.HttpResponse;
import jakarta.servlet.http.HttpServletResponse;
import tools.jackson.databind.json.JsonMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.AuthenticationException;
import org.springframework.stereotype.Component;

import java.io.IOException;

import static java.time.LocalDateTime.now;
import static org.springframework.http.HttpStatus.BAD_REQUEST;
import static org.springframework.http.HttpStatus.INTERNAL_SERVER_ERROR;
import static org.springframework.http.HttpStatus.UNAUTHORIZED;
import static org.springframework.http.MediaType.APPLICATION_JSON_VALUE;

/**
 * Writes error responses from places that run outside Spring MVC (security filters and handlers), where
 * {@code CentralExceptionHandler} cannot help. The body has the same shape as every other error, written with the
 * application's JSON mapper so it follows the same JSON settings as every other response.
 */
@Component
@Slf4j
public class ErrorResponseWriter {

    private static final String CUSTOM_ERROR_MESSAGE = "An error occurred. Please try again.";

    private final JsonMapper jsonMapper;

    public ErrorResponseWriter(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    public void processError(HttpServletResponse response, Exception exception) {
        if (exception instanceof IllegalArgumentException
                || exception instanceof JWTVerificationException
                || exception instanceof AuthenticationException) {
            log.warn("Request rejected: {}", exception.getMessage());
            writeError(response, BAD_REQUEST, exception.getMessage());
        } else {
            log.error("Request failed", exception);
            writeError(response, INTERNAL_SERVER_ERROR, CUSTOM_ERROR_MESSAGE);
        }
    }

    /**
     * 401 for a request whose token is missing or invalid, so clients know to send the user to log in again.
     * The WWW-Authenticate header tells the client which scheme is expected (RFC 6750).
     */
    public void writeUnauthorized(HttpServletResponse response, String message) {
        response.setHeader("WWW-Authenticate", "Bearer");
        writeError(response, UNAUTHORIZED, message);
    }

    public void writeError(HttpServletResponse response, HttpStatus status, String reason) {
        HttpResponse body = HttpResponse.builder()
                .timeStamp(now().toString())
                .reason(reason)
                .statusCode(status.value())
                .httpStatus(status)
                .build();
        response.setContentType(APPLICATION_JSON_VALUE);
        response.setStatus(status.value());
        try {
            jsonMapper.writeValue(response.getOutputStream(), body);
        } catch (IOException e) {
            log.error("Could not write the error response", e);
        }
    }
}
