package com.codeWithSrb.bookyourslot.util;

import com.auth0.jwt.exceptions.JWTVerificationException;
import com.codeWithSrb.bookyourslot.model.HttpResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.AuthenticationException;

import java.io.OutputStream;

import static java.time.LocalDateTime.now;
import static org.springframework.http.HttpStatus.BAD_REQUEST;
import static org.springframework.http.HttpStatus.INTERNAL_SERVER_ERROR;
import static org.springframework.http.HttpStatus.UNAUTHORIZED;
import static org.springframework.http.MediaType.APPLICATION_JSON_VALUE;

@Slf4j
public class ExceptionUtils {

    private static final String CUSTOM_ERROR_MESSAGE = "An error occurred. Please try again.";

    public static void processError(HttpServletRequest request, HttpServletResponse response, Exception exception) {
        HttpResponse httpResponse;
        if(exception instanceof IllegalArgumentException
                || exception instanceof JWTVerificationException
                || exception instanceof AuthenticationException) {
            httpResponse = getHttpResponse(response, exception.getMessage(), BAD_REQUEST);
        } else {
            httpResponse = getHttpResponse(response, CUSTOM_ERROR_MESSAGE, INTERNAL_SERVER_ERROR);
        }
        writeResponse(response, httpResponse);
        exception.printStackTrace();
        log.error(exception.getMessage());
    }

    /**
     * 401 for a request whose token is missing or invalid, so clients know to send the user to log in again.
     * The WWW-Authenticate header tells the client which scheme is expected (RFC 6750).
     */
    public static void writeUnauthorized(HttpServletResponse response, String message) {
        response.setHeader("WWW-Authenticate", "Bearer");
        writeResponse(response, getHttpResponse(response, message, UNAUTHORIZED));
    }

    private static HttpResponse getHttpResponse(HttpServletResponse response, String message, HttpStatus httpStatus) {
        HttpResponse httpResponse = HttpResponse.builder()
                .timeStamp(now().toString())
                .reason(message)
                .statusCode(httpStatus.value())
                .httpStatus(httpStatus)
                .build();

        response.setContentType(APPLICATION_JSON_VALUE);
        response.setStatus(httpStatus.value());

        return httpResponse;
    }

    private static void writeResponse(HttpServletResponse response, HttpResponse httpResponse) {
        try {
            OutputStream outputStream = response.getOutputStream();
            ObjectMapper mapper = new ObjectMapper();
            mapper.writeValue(outputStream, httpResponse);
            outputStream.flush();
        } catch (Exception e) {
            log.error(e.getMessage());
        }
    }
}