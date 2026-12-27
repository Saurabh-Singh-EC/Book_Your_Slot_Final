package com.tdd.bookyourslot.dto.user;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotEmpty;

public record LoginRequestDTO(
        @NotEmpty(message = "Email cannot be empty")
        @Email(message = "Invalid email. Please enter a valid email address")
        String email,

        // No length rule: accounts from before the 12-character rule must still log in.
        @NotEmpty(message = "Password cannot be empty")
        String password) {

    /** Without the password, in case the request is ever logged. */
    @Override
    public String toString() {
        return "LoginRequestDTO[email=" + email + "]";
    }
}
