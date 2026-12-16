package com.codeWithSrb.bookyourslot.service;

import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import static org.springframework.security.authentication.UsernamePasswordAuthenticationToken.unauthenticated;

/** Checks an email and password. A wrong pair throws BadCredentialsException, answered by CentralExceptionHandler. */
@Component
public class AuthenticatorImpl implements Authenticator {

    private final AuthenticationManager authenticationManager;

    public AuthenticatorImpl(AuthenticationManager authenticationManager) {
        this.authenticationManager = authenticationManager;
    }

    @Override
    public Authentication authenticate(String email, String password) {
        return authenticationManager.authenticate(unauthenticated(email, password));
    }
}
