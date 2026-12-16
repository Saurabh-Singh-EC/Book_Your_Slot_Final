package com.codeWithSrb.bookyourslot.util;

import com.codeWithSrb.bookyourslot.model.HttpResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.Map;

import static java.time.LocalDateTime.now;
import static org.springframework.http.HttpStatus.CREATED;
import static org.springframework.http.HttpStatus.OK;

/** Builds the standard {@link HttpResponse} envelope for successful responses. */
public final class ResponseUtils {

    private ResponseUtils() {
    }

    public static ResponseEntity<HttpResponse> ok(String message) {
        return response(OK, message, null);
    }

    public static ResponseEntity<HttpResponse> ok(String message, Map<String, ?> data) {
        return response(OK, message, data);
    }

    public static ResponseEntity<HttpResponse> created(String message, Map<String, ?> data) {
        return response(CREATED, message, data);
    }

    private static ResponseEntity<HttpResponse> response(HttpStatus status, String message, Map<String, ?> data) {
        return ResponseEntity.status(status).body(HttpResponse.builder()
                .timeStamp(now().toString())
                .httpStatus(status)
                .statusCode(status.value())
                .message(message)
                .data(data)
                .build());
    }
}
