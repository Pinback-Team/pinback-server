package com.pinback.application.google.service;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.*;

import java.io.IOException;
import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.WebClient;

import com.pinback.application.common.exception.GoogleApiException;
import com.pinback.application.common.exception.GoogleEmailMissingException;
import com.pinback.application.common.exception.GoogleNameMissingException;
import com.pinback.application.common.exception.GoogleProfileImageMissingException;
import com.pinback.application.common.exception.GoogleTokenMissingException;
import com.pinback.application.common.exception.InvalidGoogleUriException;
import com.pinback.application.fixture.LocalHttpStub;
import com.pinback.application.google.dto.response.GoogleUserInfoResponse;

import reactor.core.publisher.Mono;

class GoogleOAuthClientTest {
	private static final Duration TIMEOUT = Duration.ofSeconds(5);
	private static final String TOKEN = """
		{"access_token":"google-access","expires_in":3599,"token_type":"Bearer"}
		""";
	private static final String USER_INFO = """
		{"email":"reader@example.test","picture":"https://images.example.test/profile",
		 "name":"Fallback Name","givenName":"Given","familyName":"Family"}
		""";

	private LocalHttpStub http;
	private GoogleOAuthClient client;

	@BeforeEach
	void setUp() throws IOException {
		http = new LocalHttpStub();
		client = new GoogleOAuthClient(WebClient.builder().build(), "test-client", "test-secret",
			List.of(Version.V2.redirectUri, Version.V3.redirectUri), http.url("/token"), http.url("/userinfo"));
	}

	@AfterEach
	void tearDown() {
		http.close();
	}

	@DisplayName("버전별 리다이렉트 URI로 토큰을 요청하고 Bearer 토큰으로 사용자 정보를 조회한다")
	@ParameterizedTest(name = "{0}")
	@EnumSource(Version.class)
	void fetchesUserInfo(Version version) {
		// given
		respondJson("/token", 200, TOKEN);
		respondJson("/userinfo", 200, USER_INFO);

		// when
		GoogleUserInfoResponse result = fetch(version).block(TIMEOUT);

		// then
		assertThat(result).isEqualTo(new GoogleUserInfoResponse(
			"reader@example.test", "https://images.example.test/profile", "Given Family"));
		assertThat(http.requests()).satisfiesExactly(token -> {
			assertThat(token.method()).isEqualTo("POST");
			assertThat(token.path()).isEqualTo("/token");
			assertThat(MediaType.parseMediaType(token.contentType()).isCompatibleWith(
				MediaType.APPLICATION_FORM_URLENCODED)).isTrue();
			assertThat(token.body()).isEqualTo("code=test-code&client_id=test-client&client_secret=test-secret"
				+ "&redirect_uri=" + version.redirectUri + "&grant_type=authorization_code");
		}, userInfo -> {
			assertThat(userInfo.method()).isEqualTo("GET");
			assertThat(userInfo.path()).isEqualTo("/userinfo");
			assertThat(userInfo.authorization()).isEqualTo("Bearer google-access");
		});
	}

	@DisplayName("토큰 응답에 access_token이 없으면 사용자 정보를 요청하지 않는다")
	@ParameterizedTest(name = "{0}")
	@EnumSource(Version.class)
	void rejectsMissingAccessToken(Version version) {
		// given
		respondJson("/token", 200, """
			{"token_type":"Bearer"}
			""");

		// when / then
		assertThatThrownBy(() -> fetch(version).block(TIMEOUT)).isExactlyInstanceOf(GoogleTokenMissingException.class);
		assertThat(http.requests()).extracting(LocalHttpStub.Request::path).containsExactly("/token");
	}

	@DisplayName("빈 문자열 access_token은 누락으로 처리하지 않고 사용자 정보를 조회한다")
	@ParameterizedTest(name = "{0}")
	@EnumSource(Version.class)
	void requestsUserInfoForEmptyAccessToken(Version version) {
		// given
		respondJson("/token", 200, """
			{"access_token":""}
			""");
		respondJson("/userinfo", 200, USER_INFO);

		// when / then
		assertThat(fetch(version).block(TIMEOUT)).isEqualTo(new GoogleUserInfoResponse(
			"reader@example.test", "https://images.example.test/profile", "Given Family"));
		assertRequestedEndpoints("/userinfo");
	}

	@DisplayName("토큰 또는 사용자 정보의 4xx, 5xx 응답은 본문이 있으면 Google API 예외가 된다")
	@ParameterizedTest(name = "{0} {1} {2}")
	@CsvSource({"V2, /token, 400", "V2, /token, 500", "V2, /userinfo, 400", "V2, /userinfo, 500",
		"V3, /token, 400", "V3, /token, 500", "V3, /userinfo, 400", "V3, /userinfo, 500"})
	void mapsHttpErrorWithBody(Version version, String path, int status) {
		// given
		if (path.equals("/userinfo")) {
			respondJson("/token", 200, TOKEN);
		}
		respondJson(path, status, """
			{"error":"request_failed"}
			""");

		// when / then
		assertThatThrownBy(() -> fetch(version).block(TIMEOUT)).isExactlyInstanceOf(GoogleApiException.class);
		assertRequestedEndpoints(path);
	}

	@DisplayName("토큰 또는 사용자 정보의 빈 HTTP 본문은 오류 상태에서도 빈 결과가 된다")
	@ParameterizedTest(name = "{0} {1} {2}")
	@CsvSource({"V2, /token, 200", "V2, /token, 400", "V2, /userinfo, 500",
		"V3, /token, 500", "V3, /userinfo, 400"})
	void completesEmptyWhenHttpBodyIsEmpty(Version version, String path, int status) {
		// given
		if (path.equals("/userinfo")) {
			respondJson("/token", 200, TOKEN);
		}
		respondJson(path, status, "");

		// when / then
		assertThat(fetch(version).block(TIMEOUT)).isNull();
		assertRequestedEndpoints(path);
	}

	@DisplayName("v3는 등록되지 않은 리다이렉트 URI를 HTTP 요청 전에 거부한다")
	@Test
	void rejectsUnregisteredRedirectUri() {
		// given
		String unregisteredUri = "https://unregistered.example.test/callback";

		// when / then
		assertThatThrownBy(() -> client.fetchUserInfoV3("test-code", unregisteredUri).block(TIMEOUT))
			.isExactlyInstanceOf(InvalidGoogleUriException.class);
		assertThat(http.requests()).isEmpty();
	}

	@DisplayName("이름의 일부가 비어 있으면 전체 이름 필드를 사용한다")
	@Test
	void usesFullNameWhenNamePartsAreIncomplete() {
		// given
		respondJson("/token", 200, TOKEN);
		respondJson("/userinfo", 200, USER_INFO.replace("\"Family\"", "\" \""));

		// when / then
		assertThat(fetch(Version.V2).block(TIMEOUT)).isEqualTo(new GoogleUserInfoResponse(
			"reader@example.test", "https://images.example.test/profile", "Fallback Name"));
	}

	@DisplayName("사용자 정보의 필수 값이 빠지면 해당 필드의 예외가 발생한다")
	@ParameterizedTest(name = "{0}")
	@EnumSource(MissingUserInfo.class)
	void rejectsMissingUserInfo(MissingUserInfo missing) {
		// given
		respondJson("/token", 200, TOKEN);
		respondJson("/userinfo", 200, missing.body);

		// when / then
		assertThatThrownBy(() -> fetch(Version.V2).block(TIMEOUT)).isExactlyInstanceOf(missing.exceptionType);
	}

	private void assertRequestedEndpoints(String lastPath) {
		if (lastPath.equals("/token")) {
			assertThat(http.requests()).extracting(LocalHttpStub.Request::path).containsExactly("/token");
		} else {
			assertThat(http.requests()).extracting(LocalHttpStub.Request::path).containsExactly("/token", "/userinfo");
		}
	}

	private void respondJson(String path, int status, String body) {
		http.respond(path, status, MediaType.APPLICATION_JSON_VALUE, body.getBytes(UTF_8));
	}

	private Mono<GoogleUserInfoResponse> fetch(Version version) {
		return version == Version.V2 ? client.fetchUserInfo("test-code")
			: client.fetchUserInfoV3("test-code", version.redirectUri);
	}

	private enum Version {
		V2("https://first.example.test/callback"), V3("https://second.example.test/callback");

		private final String redirectUri;

		Version(String redirectUri) {
			this.redirectUri = redirectUri;
		}
	}

	private enum MissingUserInfo {
		EMAIL("""
			{"picture":"https://images.example.test/profile","name":"Reader"}
			""", GoogleEmailMissingException.class),
		PICTURE("""
			{"email":"reader@example.test","picture":" ","name":"Reader"}
			""", GoogleProfileImageMissingException.class),
		NAME("""
			{"email":"reader@example.test","picture":"https://images.example.test/profile","givenName":"Given"}
			""", GoogleNameMissingException.class);

		private final String body;
		private final Class<? extends Throwable> exceptionType;

		MissingUserInfo(String body, Class<? extends Throwable> exceptionType) {
			this.body = body;
			this.exceptionType = exceptionType;
		}
	}
}
