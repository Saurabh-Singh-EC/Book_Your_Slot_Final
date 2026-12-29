package com.tdd.bookyourslot.dto.user;

import jakarta.validation.constraints.NotBlank;

/** Deleting one's own account: the password is asked again, as the step cannot be undone. */
public record DeleteAccountRequestDTO(
        // No length rule: the password may be from before the 12-character rule.
        @NotBlank(message = "Password is required")
        String password) {

    /** Without the password, in case the request is ever logged. */
    @Override
    public String toString() {
        return "DeleteAccountRequestDTO[]";
    }
}
