package com.tdd.bookyourslot.dto.user;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Setting a new password with the key from a reset link. */
public record PasswordResetConfirmRequestDTO(
        @NotBlank(message = "Reset key is required")
        String key,

        @NotBlank(message = "New password cannot be empty")
        @Size(min = PasswordRules.MIN_LENGTH, max = PasswordRules.MAX_LENGTH, message = PasswordRules.LENGTH_MESSAGE)
        @Pattern(regexp = PasswordRules.ALLOWED_CHARACTERS_PATTERN, message = PasswordRules.ALLOWED_CHARACTERS_MESSAGE)
        String newPassword,

        @NotBlank(message = "Confirm password cannot be empty")
        String confirmNewPassword) {

    /** Without the key and the passwords, in case the request is ever logged. */
    @Override
    public String toString() {
        return "PasswordResetConfirmRequestDTO[]";
    }
}
