package com.pinback.infrastructure.config.google;

import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration
public class GoogleConfig {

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
		return RestClient.builder()
			.requestFactory(new JdkClientHttpRequestFactory())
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
