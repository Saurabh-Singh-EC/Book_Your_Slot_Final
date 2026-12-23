package com.tdd.bookyourslot.dto.user;

import com.fasterxml.jackson.annotation.JsonProperty;

public record AccessTokenResponseDTO(@JsonProperty("access_token") String accessToken) {
}
