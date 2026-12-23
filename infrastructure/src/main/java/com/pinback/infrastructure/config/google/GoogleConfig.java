package com.pinback.infrastructure.config.google;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration
public class GoogleConfig {

	static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(2);
	static final Duration READ_TIMEOUT = Duration.ofSeconds(3);

	@Value("${google.client-id}")
	private String clientId;

	@Value("${google.client-secret}")
	private String clientSecret;

	@Value("${google.redirect-uris}")
	private List<String> redirectUris;

	@Value("${google.token-uri}")
	private String tokenUri;

	@Value("${google.user-info-uri}")
	private String userInfoUri;

	@Bean
	public RestClient googleRestClient() {
		return createGoogleRestClient();
	}

	/**
	 * 구글 토큰, 사용자 정보, 프로필 이미지 호출용 클라이언트.
	 * 연결 2초, 읽기 3초(요청 전송부터 본문 수신 완료까지의 상한).
	 * 근거: 실측 최대 응답 0.342초, 구글 무응답 시 타임아웃이 없으면 요청 스레드가 고갈되어 다른 API까지 멈춤.
	 */
	static RestClient createGoogleRestClient() {
		HttpClient httpClient = HttpClient.newBuilder()
			.connectTimeout(CONNECT_TIMEOUT)
			.build();
		JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
		requestFactory.setReadTimeout(READ_TIMEOUT);
		return RestClient.builder()
			.requestFactory(requestFactory)
			.build();
	}

	@Bean
	public String googleClientId() {
		return clientId;
	}

	@Bean
	public String googleClientSecret() {
		return clientSecret;
	}

	@Bean
	public List<String> googleRedirectUris() {
		return redirectUris;
	}

	@Bean
	public String googleTokenUri() {
		return tokenUri;
	}

	@Bean
	public String googleUserInfoUri() {
		return userInfoUri;
	}
}
