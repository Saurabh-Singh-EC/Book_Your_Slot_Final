package com.tdd.bookyourslot.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;

import static org.springframework.http.HttpStatus.FORBIDDEN;

/** 403 for a logged-in user without the permission a route needs. */
@Component
public class AccessDeniedHandlerImpl implements AccessDeniedHandler {

    private static final String PERMISSION_DENIED = "You don't have enough permission.";

    private final ErrorResponseWriter errorResponseWriter;

    public AccessDeniedHandlerImpl(ErrorResponseWriter errorResponseWriter) {
        this.errorResponseWriter = errorResponseWriter;
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response, AccessDeniedException accessDeniedException) {
        errorResponseWriter.writeError(response, FORBIDDEN, PERMISSION_DENIED);
    }
}
