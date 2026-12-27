package com.tdd.bookyourslot.dto.user;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

public record RegisterRequestDTO(
        @NotEmpty(message = "First name cannot be empty")
        String firstName,

        @NotEmpty(message = "Last name cannot be empty")
        String lastName,

        @NotEmpty(message = "Email cannot be empty")
        @Email(message = "Invalid email. Please enter a valid email address")
        String email,

        @NotEmpty(message = "Password cannot be empty")
        @Size(min = PasswordRules.MIN_LENGTH, max = PasswordRules.MAX_LENGTH, message = PasswordRules.LENGTH_MESSAGE)
        String password,

        @NotEmpty(message = "Address cannot be empty")
        String address) {

    /** Without the password, in case the request is ever logged. */
    @Override
    public String toString() {
        return "RegisterRequestDTO[firstName=" + firstName + ", lastName=" + lastName + ", email=" + email + "]";
    }
}
