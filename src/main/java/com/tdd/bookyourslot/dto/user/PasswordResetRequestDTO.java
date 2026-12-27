package com.tdd.bookyourslot.dto.user;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotEmpty;

/** Asking for a password reset link. */
public record PasswordResetRequestDTO(
        @NotEmpty(message = "Email cannot be empty")
        @Email(message = "Invalid email. Please enter a valid email address")
        String email) {
}
