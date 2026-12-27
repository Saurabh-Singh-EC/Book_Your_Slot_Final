package com.tdd.bookyourslot.dto.user;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * The fields a user may change on their own profile; all are sent every time. The email is not one of them: changing
 * it will need a confirmation sent to the new address.
 */
public record UpdateProfileRequestDTO(
        @NotBlank(message = "First name cannot be empty")
        @Size(max = 255, message = "First name must be at most 255 characters long.")
        String firstName,

        @NotBlank(message = "Last name cannot be empty")
        @Size(max = 255, message = "Last name must be at most 255 characters long.")
        String lastName,

        @NotBlank(message = "Address cannot be empty")
        @Size(max = 255, message = "Address must be at most 255 characters long.")
        String address) {
}
