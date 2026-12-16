package com.codeWithSrb.bookyourslot.service;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import static com.codeWithSrb.bookyourslot.util.ExceptionUtils.processError;
import static org.springframework.security.authentication.UsernamePasswordAuthenticationToken.unauthenticated;

@Component
public class AuthenticatorImpl implements Authenticator {

    private final AuthenticationManager authenticationManager;
    private final HttpServletResponse response;

    public AuthenticatorImpl(AuthenticationManager authenticationManager,
                             HttpServletResponse response) {
        this.authenticationManager = authenticationManager;
        this.response = response;
    }

    @Override
    public Authentication authenticate(String email, String password) {
        try {
            return authenticationManager.authenticate(unauthenticated(email, password));
        } catch (Exception exception) {
            processError(response, exception);
            throw exception;
        }
    }
}