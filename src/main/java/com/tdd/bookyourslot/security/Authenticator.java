package com.tdd.bookyourslot.security;

import org.springframework.security.core.Authentication;

public interface Authenticator {

    Authentication authenticate(String name, String credential);
}
