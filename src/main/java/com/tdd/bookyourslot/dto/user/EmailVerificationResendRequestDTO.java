package com.tdd.bookyourslot.dto.user;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotEmpty;

/** Asking for a new email verification link. */
public record EmailVerificationResendRequestDTO(
        @NotEmpty(message = "Email cannot be empty")
        @Email(message = "Invalid email. Please enter a valid email address")
        String email) {
}
