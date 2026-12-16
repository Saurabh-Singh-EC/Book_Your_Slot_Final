package com.codeWithSrb.bookyourslot.controller;

import com.codeWithSrb.bookyourslot.model.HttpResponse;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.web.servlet.error.ErrorController;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import static java.time.LocalDateTime.now;

/**
 * Answers errors that happen outside Spring MVC (the servlet container forwards them to /error), with the
 * same JSON body as every other error and the real status code. Replaces Spring Boot's default error page.
 */
@RestController
public class ApiErrorController implements ErrorController {

    static final String NOT_FOUND_MESSAGE = "The requested resource was not found.";
    static final String GENERIC_ERROR_MESSAGE = "Something went wrong. Please try again.";

    @RequestMapping("/error")
    public ResponseEntity<HttpResponse> error(HttpServletRequest request) {
        HttpStatus status = statusOf(request);
        String reason = status == HttpStatus.NOT_FOUND ? NOT_FOUND_MESSAGE
                : status.is5xxServerError() ? GENERIC_ERROR_MESSAGE
                : status.getReasonPhrase() + ".";
        return ResponseEntity.status(status).body(HttpResponse.builder()
                .timeStamp(now().toString())
                .httpStatus(status)
                .statusCode(status.value())
                .reason(reason)
                .build());
    }

    /** The status of the forwarded error; 404 when /error is requested directly. */
    private static HttpStatus statusOf(HttpServletRequest request) {
        Object code = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
        HttpStatus status = code instanceof Integer value ? HttpStatus.resolve(value) : null;
        return status != null ? status : HttpStatus.NOT_FOUND;
    }
}
