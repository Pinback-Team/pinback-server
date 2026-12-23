package com.pinback.api.config.security;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.*;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import com.pinback.api.auth.controller.AuthController;
import com.pinback.api.config.cors.CorsConfig;
import com.pinback.api.config.filter.JwtAuthenticationFilter;
import com.pinback.api.test.controller.HealthController;
import com.pinback.api.test.controller.TestController;
import com.pinback.application.auth.usecase.AuthUsecase;
import com.pinback.application.test.usecase.TestUsecase;
import com.pinback.infrastructure.jwt.JwtUtil;
import com.pinback.infrastructure.jwt.exception.InvalidTokenException;

@SpringJUnitWebConfig(SecurityConfigTest.MvcConfig.class)
@TestPropertySource(properties = "pinback.test-api.enabled=true")
class SecurityConfigTest {
	private static final String V1_AUTH = "/api/v1/auth";
	private static final String V1_TEST = "/api/v1/test";
	private static final String PROTECTED_PATH = "/api/v1/articles/saved";
	private static final String INVALID_TOKEN_BODY = """
		{"code":"c40101","message":"유효하지 않은 토큰입니다."}
		""";

	@Autowired
	private WebApplicationContext context;
	@Autowired
	private FilterChainProxy securityFilterChain;
	@Autowired
	private RequestMappingHandlerMapping handlerMapping;
	@MockitoBean
	private TestUsecase testPort;
	@MockitoBean
	private AuthUsecase authUsecase;
	@MockitoBean
	private JwtUtil jwtUtil;

	private MockMvc mvc;

	@BeforeEach
	void setUp() {
		mvc = webAppContextSetup(context).addFilters(securityFilterChain).build();
	}

	@DisplayName("제거된 v1 토큰 발급 경로는 비인증 요청을 거부한다")
	@Test
	void rejectsAnonymousRequestsToRemovedTokenRoute() throws Exception {
		mvc.perform(get(V1_AUTH + "/token").param("email", "x"))
			.andExpect(status().isUnauthorized());
	}

	@DisplayName("v1 토큰 발급 핸들러는 등록되지 않는다")
	@Test
	void doesNotMapRemovedTokenRoute() {
		assertThat(handlerMapping.getHandlerMethods().keySet())
			.flatExtracting(mapping -> mapping.getPatternValues())
			.doesNotContain(V1_AUTH + "/token");
	}

	@DisplayName("비인증 헬스 체크의 상태와 본문은 그대로 유지된다")
	@Test
	void healthRemainsPublic() throws Exception {
		mvc.perform(get(V1_TEST + "/health"))
			.andExpect(status().isOk())
			.andExpect(content().json("""
				{"code":"s2000","message":"요청이 성공했습니다.","data":"OK"}
				""", JsonCompareMode.STRICT));
	}

	@DisplayName("설정을 켜면 테스트 컨트롤러가 등록된다")
	@Test
	void registersTestControllerWhenEnabled() {
		assertThat(context.getBeansOfType(TestController.class)).hasSize(1);
	}

	@DisplayName("테스트 API를 켜도 비인증 푸시 요청을 거부한다")
	@Test
	void rejectsAnonymousPushWhenTestApiIsEnabled() throws Exception {
		mvc.perform(post(V1_TEST + "/push").contentType(MediaType.APPLICATION_JSON).content("{}"))
			.andExpect(status().isUnauthorized());
		verifyNoInteractions(testPort);
	}

	@DisplayName("Bearer 형식이 아닌 Authorization 헤더는 INVALID_TOKEN 으로 거부한다")
	@ParameterizedTest(name = "{0}")
	@ValueSource(strings = {"x", "Token abc", "Bearerabc"})
	void rejectsMalformedAuthorizationHeader(String header) throws Exception {
		mvc.perform(get(PROTECTED_PATH).header("Authorization", header))
			.andExpect(status().isUnauthorized())
			.andExpect(content().json(INVALID_TOKEN_BODY, JsonCompareMode.STRICT));
		verifyNoInteractions(jwtUtil);
	}

	@DisplayName("Bearer 접두사 뒤에 토큰이 없으면 INVALID_TOKEN 으로 거부한다")
	@ParameterizedTest(name = "{0}")
	@ValueSource(strings = {"Bearer ", "Bearer    "})
	void rejectsBlankBearerToken(String header) throws Exception {
		mvc.perform(get(PROTECTED_PATH).header("Authorization", header))
			.andExpect(status().isUnauthorized())
			.andExpect(content().json(INVALID_TOKEN_BODY, JsonCompareMode.STRICT));
		verifyNoInteractions(jwtUtil);
	}

	@DisplayName("Bearer 형식이지만 유효하지 않은 토큰은 INVALID_TOKEN 으로 거부한다")
	@Test
	void rejectsInvalidBearerToken() throws Exception {
		when(jwtUtil.extractId("invalid-token")).thenThrow(new InvalidTokenException());

		mvc.perform(get(PROTECTED_PATH).header("Authorization", "Bearer invalid-token"))
			.andExpect(status().isUnauthorized())
			.andExpect(content().json(INVALID_TOKEN_BODY, JsonCompareMode.STRICT));
	}

	@DisplayName("유효한 Bearer 토큰이면 스킴 대소문자와 관계없이 인증 후 보호 경로에 접근한다")
	@ParameterizedTest(name = "{0}")
	@ValueSource(strings = {"Bearer", "bearer", "BEARER"})
	void acceptsValidBearerToken(String scheme) throws Exception {
		when(jwtUtil.extractId("valid-token")).thenReturn(UUID.randomUUID());

		mvc.perform(get(PROTECTED_PATH).header("Authorization", scheme + " valid-token"))
			.andExpect(status().isNoContent());
	}

	@DisplayName("기존 공개 API와 문서 경로는 인증 없이 통과한다")
	@ParameterizedTest(name = "{0} {1}")
	@CsvSource({
		"POST, /api/v1/auth/signup",
		"POST, /api/v2/auth/signup",
		"POST, /api/v3/auth/signup",
		"POST, /api/v2/auth/google",
		"POST, /api/v3/auth/google",
		"POST, /api/v3/auth/reissue",
		"GET, /swagger-ui/index.html",
		"GET, /swagger-ui.html",
		"GET, /v3/api-docs/swagger-config",
		"GET, /swagger-resources/configuration/ui",
		"GET, /docs/index.html",
		"GET, /login/google",
		"GET, /oauth/callback",
		"GET, /login/oauth2/code/google",
		"GET, /api/v3/enums/jobs"
	})
	void preservesPublicRoutes(String method, String path) throws Exception {
		var expectedStatus = path.equals(V1_AUTH + "/signup") ? status().isBadRequest() : status().isNoContent();
		mvc.perform(request(HttpMethod.valueOf(method), path))
			.andExpect(expectedStatus);
	}

	@DisplayName("공통 경로는 기존 인가 허용 목록에 그대로 남는다")
	@ParameterizedTest(name = "{0}")
	@ValueSource(strings = {"/actuator/health", "/favicon.ico", "/error"})
	void preservesCommonAuthorizationRules(String path) throws Exception {
		// 이 경로들은 기존 JWT 필터의 제외 목록에 없으므로 인가 규칙만 확인한다.
		AuthorizationFilter authorization = securityFilterChain.getFilters(path).stream()
			.filter(AuthorizationFilter.class::isInstance)
			.map(AuthorizationFilter.class::cast)
			.findFirst().orElseThrow();

		webAppContextSetup(context).addFilters(authorization).build()
			.perform(get(path))
			.andExpect(status().isNoContent());
	}

	@Configuration(proxyBeanMethods = false)
	@EnableWebMvc
	@Import({SecurityConfig.class, CorsConfig.class, JwtAuthenticationFilter.class, HealthController.class,
		TestController.class, AuthController.class, RouteProbe.class})
	static class MvcConfig {
	}

	@RestController
	static class RouteProbe {
		@RequestMapping("/**")
		@ResponseStatus(HttpStatus.NO_CONTENT)
		void reachedMvc() {
		}
	}
}
