package com.tdd.bookyourslot.dto.user;

import com.fasterxml.jackson.annotation.JsonProperty;

/** Token fields use OAuth 2's snake_case names, as the refresh-token request does. */
public record LoginResponseDTO(@JsonProperty("access_token") String accessToken,
                               @JsonProperty("refresh_token") String refreshToken,
                               UserResponseDTO user) {
}
