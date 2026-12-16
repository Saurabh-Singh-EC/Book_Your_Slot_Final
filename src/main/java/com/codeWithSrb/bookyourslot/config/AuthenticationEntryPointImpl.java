package com.codeWithSrb.bookyourslot.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;

import static com.codeWithSrb.bookyourslot.util.ExceptionUtils.writeError;
import static org.springframework.http.HttpStatus.UNAUTHORIZED;

/** 401 for a request that reaches a protected route without being authenticated. */
@Component
public class AuthenticationEntryPointImpl implements AuthenticationEntryPoint {

    private static final String AUTHENTICATION_ERROR = "Please login to access this resource.";

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response, AuthenticationException authException) {
        writeError(response, UNAUTHORIZED, AUTHENTICATION_ERROR);
    }
}
