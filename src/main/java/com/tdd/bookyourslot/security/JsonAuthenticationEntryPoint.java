package com.tdd.bookyourslot.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;

import static org.springframework.http.HttpStatus.UNAUTHORIZED;

@Component
public class JsonAuthenticationEntryPoint implements AuthenticationEntryPoint {

    private static final String AUTHENTICATION_ERROR = "Please login to access this resource.";

    private final ErrorResponseWriter errorResponseWriter;

    public JsonAuthenticationEntryPoint(ErrorResponseWriter errorResponseWriter) {
        this.errorResponseWriter = errorResponseWriter;
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response, AuthenticationException authException) {
        errorResponseWriter.writeError(response, UNAUTHORIZED, AUTHENTICATION_ERROR);
    }
}
