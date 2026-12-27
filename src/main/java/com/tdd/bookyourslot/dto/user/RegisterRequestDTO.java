package com.tdd.bookyourslot.dto.user;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record RegisterRequestDTO(
        @NotBlank(message = "First name cannot be empty")
        @Size(max = 255, message = "First name must be at most 255 characters long.")
        String firstName,

        @NotBlank(message = "Last name cannot be empty")
        @Size(max = 255, message = "Last name must be at most 255 characters long.")
        String lastName,

        @NotEmpty(message = "Email cannot be empty")
        @Email(message = "Invalid email. Please enter a valid email address")
        @Size(max = 255, message = "Email must be at most 255 characters long.")
        String email,

        @NotEmpty(message = "Password cannot be empty")
        @Size(min = PasswordRules.MIN_LENGTH, max = PasswordRules.MAX_LENGTH, message = PasswordRules.LENGTH_MESSAGE)
        @Pattern(regexp = PasswordRules.ALLOWED_CHARACTERS_PATTERN, message = PasswordRules.ALLOWED_CHARACTERS_MESSAGE)
        String password,

        @NotBlank(message = "Address cannot be empty")
        @Size(max = 255, message = "Address must be at most 255 characters long.")
        String address) {

    /** Without the password, in case the request is ever logged. */
    @Override
    public String toString() {
        return "RegisterRequestDTO[firstName=" + firstName + ", lastName=" + lastName + ", email=" + email + "]";
    }
}
