package com.tdd.bookyourslot.dto.user;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** A logged-in user changing their password. */
public record ChangePasswordRequestDTO(
        // No length rule: the old password may be from before the 12-character rule.
        @NotBlank(message = "Old password cannot be empty")
        String oldPassword,

        @NotBlank(message = "New password cannot be empty")
        @Size(min = PasswordRules.MIN_LENGTH, max = PasswordRules.MAX_LENGTH, message = PasswordRules.LENGTH_MESSAGE)
        @Pattern(regexp = PasswordRules.ALLOWED_CHARACTERS_PATTERN, message = PasswordRules.ALLOWED_CHARACTERS_MESSAGE)
        String newPassword,

        @NotBlank(message = "Confirm password cannot be empty")
        String confirmNewPassword) {

    /** Without the passwords, in case the request is ever logged. */
    @Override
    public String toString() {
        return "ChangePasswordRequestDTO[]";
    }
}
