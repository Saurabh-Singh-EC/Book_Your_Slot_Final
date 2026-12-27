package com.tdd.bookyourslot.enumeration;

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

    public List<String> permissions() {
        return permissions;
    }
}
