package com.pinback.api.google.controller;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.*;

import java.util.Collection;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import com.pinback.api.config.exception.GlobalExceptionHandler;
import com.pinback.application.auth.usecase.AuthUsecase;
import com.pinback.application.common.exception.GoogleApiException;
import com.pinback.application.common.exception.InvalidGoogleUriException;
import com.pinback.application.google.dto.GoogleLoginCommand;
import com.pinback.application.google.dto.GoogleLoginCommandV3;
import com.pinback.application.google.dto.response.GoogleLoginResponse;
import com.pinback.application.google.dto.response.GoogleLoginResponseV3;
import com.pinback.application.google.dto.response.GoogleUserInfoResponse;
import com.pinback.application.google.usecase.GoogleUsecase;

@SpringJUnitWebConfig(GoogleLoginControllerTest.MvcConfig.class)
@TestPropertySource(properties = "jwt.refreshExpirationPeriod=90500")
class GoogleLoginControllerTest {
	private static final UUID USER_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");
	private static final String EMAIL = "reader@example.test";
	private static final String PICTURE_URL = "https://images.example.test/profile";
	private static final String NAME = "Google Reader";
	private static final String REDIRECT_URI = "https://login.example.test/callback";
	private static final String CODE = "test-code";
	private static final String ACCESS_TOKEN = "app-access";
	private static final String REFRESH_TOKEN = "app-refresh";
	private static final GoogleUserInfoResponse GOOGLE_INFO = new GoogleUserInfoResponse(EMAIL, PICTURE_URL, NAME);

	@Autowired
	private WebApplicationContext context;
	@MockitoBean
	private GoogleUsecase googleUsecase;
	@MockitoBean
	private AuthUsecase authUsecase;

	private MockMvc mvc;

	@BeforeEach
	void setUp() {
		mvc = webAppContextSetup(context).build();
	}

	@DisplayName("v2 일반 로그인은 액세스 토큰을 JSON으로 반환하고 쿠키는 설정하지 않는다")
	@Test
	void v2ReturnsLoggedInResponse() throws Exception {
		// given
		givenGoogleInfo(Version.V2, GOOGLE_INFO);
		when(authUsecase.getInfoAndToken(EMAIL, PICTURE_URL, NAME))
			.thenReturn(GoogleLoginResponse.loggedIn(USER_ID, EMAIL, ACCESS_TOKEN));

		// when / then
		postLogin(Version.V2)
			.andExpect(status().isOk())
			.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
			.andExpect(content().json("""
				{"code":"s2000","message":"요청이 성공했습니다.","data":{
				  "isUser":true,"userId":"11111111-1111-4111-8111-111111111111",
				  "email":"reader@example.test","accessToken":"app-access"}}
				""", JsonCompareMode.STRICT))
			.andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
	}

	@DisplayName("v2 임시 로그인은 JSON에 null 액세스 토큰을 포함하고 쿠키는 설정하지 않는다")
	@Test
	void v2ReturnsTemporaryLoginResponse() throws Exception {
		// given
		givenGoogleInfo(Version.V2, GOOGLE_INFO);
		when(authUsecase.getInfoAndToken(EMAIL, PICTURE_URL, NAME))
			.thenReturn(GoogleLoginResponse.tempLogin(USER_ID, EMAIL));

		// when / then
		postLogin(Version.V2)
			.andExpect(status().isOk())
			.andExpect(content().json("""
				{"code":"s2000","message":"요청이 성공했습니다.","data":{
				  "isUser":false,"userId":"11111111-1111-4111-8111-111111111111",
				  "email":"reader@example.test","accessToken":null}}
				""", JsonCompareMode.STRICT))
			.andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
	}

	@DisplayName("v3 일반 로그인은 직무 정보와 두 토큰을 JSON으로 반환하고 리프레시 쿠키도 설정한다")
	@Test
	void v3ReturnsLoggedInResponseWithRefreshCookie() throws Exception {
		// given
		givenGoogleInfo(Version.V3, GOOGLE_INFO);
		when(authUsecase.getInfoAndTokenV3(EMAIL, PICTURE_URL, NAME)).thenReturn(
			GoogleLoginResponseV3.loggedIn(true, "개발", USER_ID, EMAIL, ACCESS_TOKEN, REFRESH_TOKEN));

		// when / then
		postLogin(Version.V3)
			.andExpect(status().isOk())
			.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
			.andExpect(content().json("""
				{"code":"s2000","message":"요청이 성공했습니다.","data":{
				  "isUser":true,"hasJob":true,"jobRole":"개발","userId":"11111111-1111-4111-8111-111111111111",
				  "email":"reader@example.test","accessToken":"app-access","refreshToken":"app-refresh"}}
				""", JsonCompareMode.STRICT))
			.andExpect(result -> assertRefreshCookie(result.getResponse().getHeaders(HttpHeaders.SET_COOKIE),
				REFRESH_TOKEN));
	}

	@DisplayName("v3 임시 로그인은 직무와 토큰을 null로 반환하고 리프레시 쿠키의 값은 비어 있다")
	@Test
	void v3ReturnsTemporaryLoginResponseWithEmptyRefreshCookie() throws Exception {
		// given
		givenGoogleInfo(Version.V3, GOOGLE_INFO);
		when(authUsecase.getInfoAndTokenV3(EMAIL, PICTURE_URL, NAME))
			.thenReturn(GoogleLoginResponseV3.tempLogin(USER_ID, EMAIL));

		// when / then
		postLogin(Version.V3)
			.andExpect(status().isOk())
			.andExpect(content().json("""
				{"code":"s2000","message":"요청이 성공했습니다.","data":{
				  "isUser":false,"hasJob":false,"jobRole":null,"userId":"11111111-1111-4111-8111-111111111111",
				  "email":"reader@example.test","accessToken":null,"refreshToken":null}}
				""", JsonCompareMode.STRICT))
			.andExpect(result -> assertRefreshCookie(result.getResponse().getHeaders(HttpHeaders.SET_COOKIE), ""));
	}

	@DisplayName("구글 API 예외는 양 버전에서 500 오류 JSON이 되고 쿠키는 설정하지 않는다")
	@ParameterizedTest(name = "{0}")
	@EnumSource(Version.class)
	void returnsGoogleApiError(Version version) throws Exception {
		// given
		givenGoogleError(version, new GoogleApiException());

		// when / then
		postLogin(version)
			.andExpect(status().isInternalServerError())
			.andExpect(content().json("""
				{"code":"s50001","message":"Google API 처리 중 오류가 발생했습니다."}
				""", JsonCompareMode.STRICT))
			.andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
		verifyNoInteractions(authUsecase);
	}

	@DisplayName("v3에서 미등록 리다이렉트 URI 예외는 400 오류 JSON으로 반환된다")
	@Test
	void v3ReturnsInvalidRedirectUriError() throws Exception {
		// given
		givenGoogleError(Version.V3, new InvalidGoogleUriException());

		// when / then
		postLogin(Version.V3)
			.andExpect(status().isBadRequest())
			.andExpect(content().json("""
				{"code":"c40007","message":"등록되지 않은 리다이렉트 uri 입니다"}
				""", JsonCompareMode.STRICT))
			.andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
		verifyNoInteractions(authUsecase);
	}

	@DisplayName("구글 사용자 정보가 빈 결과면 양 버전에서 본문 없는 200으로 끝난다")
	@ParameterizedTest(name = "{0}")
	@EnumSource(Version.class)
	void returnsEmptyOkWhenGoogleInfoIsEmpty(Version version) throws Exception {
		// given
		givenGoogleInfo(version, null);

		// when / then
		postLogin(version)
			.andExpect(status().isOk())
			.andExpect(content().string(""))
			.andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
		verifyNoInteractions(authUsecase);
	}

	@DisplayName("필수 요청 필드가 없으면 로그인 호출 전에 400 오류 JSON을 반환한다")
	@ParameterizedTest(name = "{0}")
	@CsvSource({
		"V2, {}, 인가 코드(code)는 비어있을 수 없습니다.",
		"V3, {\"code\":\"test-code\"}, 구글 로그인 리다이렉션 uri는 비어있을 수 없습니다."
	})
	void rejectsMissingRequestField(Version version, String body, String message) throws Exception {
		// when / then
		mvc.perform(post(version.path).contentType(MediaType.APPLICATION_JSON).content(body))
			.andExpect(request().asyncNotStarted())
			.andExpect(status().isBadRequest())
			.andExpect(content().json("""
				{"code":"c40000","message":"%s"}
				""".formatted(message), JsonCompareMode.STRICT))
			.andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
		verifyNoInteractions(googleUsecase, authUsecase);
	}

	private ResultActions postLogin(Version version) throws Exception {
		return mvc.perform(post(version.path).contentType(MediaType.APPLICATION_JSON).content(version.body))
			.andExpect(request().asyncNotStarted());
	}

	private void givenGoogleInfo(Version version, GoogleUserInfoResponse result) {
		if (version == Version.V2) {
			when(googleUsecase.getUserInfo(new GoogleLoginCommand(CODE))).thenReturn(result);
		} else {
			when(googleUsecase.getUserInfoV3(new GoogleLoginCommandV3(CODE, REDIRECT_URI))).thenReturn(result);
		}
	}

	private void givenGoogleError(Version version, RuntimeException failure) {
		if (version == Version.V2) {
			when(googleUsecase.getUserInfo(new GoogleLoginCommand(CODE))).thenThrow(failure);
		} else {
			when(googleUsecase.getUserInfoV3(new GoogleLoginCommandV3(CODE, REDIRECT_URI))).thenThrow(failure);
		}
	}

	private void assertRefreshCookie(Collection<String> headers, String value) {
		assertThat(headers).singleElement().satisfies(header -> assertThat(header.split("; "))
			.contains("refreshToken=" + value, "Path=/", "Max-Age=90", "Secure", "HttpOnly", "SameSite=None"));
	}

	private enum Version {
		V2("/api/v2/auth/google", """
			{"code":"test-code"}
			"""),
		V3("/api/v3/auth/google", """
			{"code":"test-code","uri":"https://login.example.test/callback"}
			""");

		private final String path;
		private final String body;

		Version(String path, String body) {
			this.path = path;
			this.body = body;
		}
	}

	@Configuration(proxyBeanMethods = false)
	@EnableWebMvc
	@Import({GoogleLoginController.class, GoogleLoginControllerV3.class, GlobalExceptionHandler.class})
	static class MvcConfig {
	}
}
