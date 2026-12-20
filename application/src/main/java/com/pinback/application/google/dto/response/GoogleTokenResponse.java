package com.pinback.application.google.dto.response;

import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.annotation.JsonNaming;

@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record GoogleTokenResponse(
	String accessToken,
	String expiresIn,
	String tokenType,
	String scope,
	String idToken
) {
}
