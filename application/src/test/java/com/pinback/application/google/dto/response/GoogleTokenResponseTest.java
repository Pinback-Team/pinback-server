package com.pinback.application.google.dto.response;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeStrategies;
import org.springframework.web.reactive.function.client.WebClient;

import reactor.core.publisher.Mono;

class GoogleTokenResponseTest {

	// Google 토큰 엔드포인트 응답 형태 (expires_in은 숫자로 온다)
	private static final String TOKEN_RESPONSE_JSON = """
		{
		  "access_token": "ya29.test-access-token",
		  "expires_in": 3599,
		  "token_type": "Bearer",
		  "scope": "openid https://www.googleapis.com/auth/userinfo.email",
		  "id_token": "eyJhbGciOiJSUzI1NiJ9.test.signature"
		}
		""";

	@DisplayName("Google 토큰 응답의 snake_case 필드를 GoogleTokenResponse로 읽을 수 있다")
	@Test
	void readGoogleTokenResponse() {
		// given: GoogleConfig와 같이 WebClient.builder()로 만들고, 응답만 고정한다
		WebClient webClient = WebClient.builder()
			.exchangeFunction(request -> Mono.just(
				ClientResponse.create(HttpStatus.OK, ExchangeStrategies.withDefaults())
					.header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
					.body(TOKEN_RESPONSE_JSON)
					.build()))
			.build();

		// when: GoogleOAuthClient와 같은 방식으로 요청하고 본문을 읽는다
		GoogleTokenResponse response = webClient.post()
			.uri("https://oauth2.googleapis.com/token")
			.contentType(MediaType.APPLICATION_FORM_URLENCODED)
			.bodyValue("code=test-code&grant_type=authorization_code")
			.retrieve()
			.bodyToMono(GoogleTokenResponse.class)
			.block();

		// then
		assertThat(response).isNotNull();
		assertThat(response.accessToken()).isEqualTo("ya29.test-access-token");
		assertThat(response.expiresIn()).isEqualTo("3599");
		assertThat(response.tokenType()).isEqualTo("Bearer");
		assertThat(response.scope()).isEqualTo("openid https://www.googleapis.com/auth/userinfo.email");
		assertThat(response.idToken()).isEqualTo("eyJhbGciOiJSUzI1NiJ9.test.signature");
	}
}
