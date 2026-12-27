package com.tdd.bookyourslot.enumeration;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.ArrayList;
import java.util.List;

/**
 * What an account may do. Stored by name on the user (user_info.role); the permissions are what the security rules
 * check (SecurityConfiguration) and what access tokens carry.
 */
public enum Role {

    USER("USER:READ", "USER:WRITE", "USER:DELETE", "USER:CREATE"),
    ADMIN("ADMIN:READ", "ADMIN:WRITE", "ADMIN:DELETE", "ADMIN:CREATE");

    private final List<String> permissions;

    Role(String... permissions) {
        this.permissions = List.of(permissions);
    }

    /** The permissions and ROLE_ followed by the name, as Spring Security authorities. */
    public List<GrantedAuthority> authorities() {
        List<GrantedAuthority> authorities = new ArrayList<>();
        permissions.forEach(permission -> authorities.add(new SimpleGrantedAuthority(permission)));
        authorities.add(new SimpleGrantedAuthority("ROLE_" + name()));
        return List.copyOf(authorities);
    }
}
