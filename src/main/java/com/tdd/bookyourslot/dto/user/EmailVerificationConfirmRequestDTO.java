package com.tdd.bookyourslot.dto.user;

import jakarta.validation.constraints.NotBlank;

/** Confirming an email address with the key from a verification link. */
public record EmailVerificationConfirmRequestDTO(
        @NotBlank(message = "Verification key is required")
        String key) {

    /** Without the key, in case the request is ever logged. */
    @Override
    public String toString() {
        return "EmailVerificationConfirmRequestDTO[]";
    }
}
