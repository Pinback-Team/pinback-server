package com.pinback.application.google.dto.response;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.*;

import java.io.IOException;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import com.pinback.application.fixture.LocalHttpStub;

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
	void readGoogleTokenResponse() throws IOException {
		try (LocalHttpStub http = new LocalHttpStub()) {
			// given: 로컬 서버에서 고정된 응답을 돌려준다
			http.respond("/token", 200, MediaType.APPLICATION_JSON_VALUE, TOKEN_RESPONSE_JSON.getBytes(UTF_8));

			// when: GoogleOAuthClient와 같은 방식으로 요청하고 본문을 읽는다
			GoogleTokenResponse response = http.restClient().post()
				.uri(http.url("/token"))
				.contentType(MediaType.APPLICATION_FORM_URLENCODED)
				.body("code=test-code&grant_type=authorization_code")
				.retrieve()
				.body(GoogleTokenResponse.class);

			// then
			assertThat(response).isNotNull();
			assertThat(response.accessToken()).isEqualTo("ya29.test-access-token");
			assertThat(response.expiresIn()).isEqualTo("3599");
			assertThat(response.tokenType()).isEqualTo("Bearer");
			assertThat(response.scope()).isEqualTo("openid https://www.googleapis.com/auth/userinfo.email");
			assertThat(response.idToken()).isEqualTo("eyJhbGciOiJSUzI1NiJ9.test.signature");
		}
	}
}
