package com.tdd.bookyourslot.dto.user;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;

/** Body of the refresh-token request. Same field name as in the login response. */
public record RefreshTokenRequestDTO(
        @NotBlank(message = "Refresh token is required")
        @JsonProperty("refresh_token")
        String refreshToken) {

    /** Without the token, in case the request is ever logged. */
    @Override
    public String toString() {
        return "RefreshTokenRequestDTO[]";
    }
}
