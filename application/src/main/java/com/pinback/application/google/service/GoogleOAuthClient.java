package com.pinback.application.google.service;

import java.nio.charset.StandardCharsets;
import java.util.List;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import com.pinback.application.common.exception.GoogleApiException;
import com.pinback.application.common.exception.GoogleEmailMissingException;
import com.pinback.application.common.exception.GoogleNameMissingException;
import com.pinback.application.common.exception.GoogleProfileImageMissingException;
import com.pinback.application.common.exception.GoogleTokenMissingException;
import com.pinback.application.common.exception.InvalidGoogleUriException;
import com.pinback.application.google.dto.response.GoogleApiResponse;
import com.pinback.application.google.dto.response.GoogleTokenResponse;
import com.pinback.application.google.dto.response.GoogleUserInfoResponse;
import com.pinback.application.google.port.out.GoogleOAuthPort;

import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
public class GoogleOAuthClient implements GoogleOAuthPort {
	private final RestClient googleRestClient;
	private final String googleClientId;
	private final String googleClientSecret;
	private final List<String> googleRedirectUris;
	private final String googleTokenUri;
	private final String googleUserInfoUri;

	public GoogleOAuthClient(
		RestClient googleRestClient,
		@Qualifier("googleClientId") String googleClientId,
		@Qualifier("googleClientSecret") String googleClientSecret,
		@Qualifier("googleRedirectUris") List<String> googleRedirectUris,
		@Qualifier("googleTokenUri") String googleTokenUri,
		@Qualifier("googleUserInfoUri") String googleUserInfoUri) {
		this.googleRestClient = googleRestClient;
		this.googleClientId = googleClientId;
		this.googleClientSecret = googleClientSecret;
		this.googleRedirectUris = googleRedirectUris;
		this.googleTokenUri = googleTokenUri;
		this.googleUserInfoUri = googleUserInfoUri;
	}

	@Override
	public GoogleUserInfoResponse fetchUserInfo(String code) {
		return fetchUserInfoWithRedirectUri(code, googleRedirectUris.getFirst());
	}

	@Override
	public GoogleUserInfoResponse fetchUserInfoV3(String code, String uri) {
		if (!googleRedirectUris.contains(uri)) {
			log.error("허용되지 않은 Redirect URI 요청: {}", uri);
			throw new InvalidGoogleUriException();
		}
		return fetchUserInfoWithRedirectUri(code, uri);
	}

	private GoogleUserInfoResponse fetchUserInfoWithRedirectUri(String code, String uri) {
		GoogleTokenResponse tokenResponse = requestAccessToken(code, uri);
		if (tokenResponse == null) {
			return null;
		}
		if (tokenResponse.accessToken() == null) {
			log.info("tokenResponse: {}", tokenResponse);
			log.error("Google Access Token 획득 실패: 응답 본문에 토큰이 없습니다. Code: {}", code);
			throw new GoogleTokenMissingException();
		}
		return getUserInfo(tokenResponse.accessToken());
	}

	private GoogleTokenResponse requestAccessToken(String code, String uri) {
		log.info("redirect: {}", uri);
		String requestBody = "code=" + code +
			"&client_id=" + googleClientId +
			"&client_secret=" + googleClientSecret +
			"&redirect_uri=" + uri +
			"&grant_type=authorization_code";

		return googleRestClient.post()
			.uri(googleTokenUri)
			.contentType(MediaType.APPLICATION_FORM_URLENCODED)
			.body(requestBody)
			.retrieve()
			.onStatus(HttpStatusCode::isError, googleApiErrorHandler("GoogleOAuth API"))
			.body(GoogleTokenResponse.class);
	}

	private GoogleUserInfoResponse getUserInfo(String accessToken) {
		GoogleApiResponse apiData = googleRestClient.get()
			.uri(googleUserInfoUri)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
			.retrieve()
			.onStatus(HttpStatusCode::isError, googleApiErrorHandler("Google UserInfo API"))
			.body(GoogleApiResponse.class);
		if (apiData == null) {
			return null;
		}

		log.info("Google UserInfo API 전체 응답 데이터: {}", apiData);
		if (apiData.email() == null || apiData.email().isBlank()) {
			log.error("Google UserInfo 응답에 이메일 필드가 누락되었습니다.");
			throw new GoogleEmailMissingException();
		}
		if (apiData.picture() == null || apiData.picture().isBlank()) {
			log.error("Google UserInfo 응답에 프로필 필드가 누락되었습니다.");
			throw new GoogleProfileImageMissingException();
		}

		String securedName = getSecuredName(apiData);
		if (securedName.isBlank()) {
			log.error("Google UserInfo 응답에 이름 필드가 누락되었습니다.");
			throw new GoogleNameMissingException();
		}
		return GoogleUserInfoResponse.from(apiData.email(), apiData.picture(), securedName);
	}

	private RestClient.ResponseSpec.ErrorHandler googleApiErrorHandler(String apiName) {
		return (request, response) -> {
			byte[] body = response.getBody().readAllBytes();
			// 오류 상태라도 본문이 비어 있으면 빈 결과로 처리한다.
			if (body.length > 0) {
				log.error("[{} 에러] HTTP Status: {}, Detail: {}", apiName, response.getStatusCode(),
					new String(body, StandardCharsets.UTF_8));
				throw new GoogleApiException();
			}
		};
	}

	private String getSecuredName(GoogleApiResponse apiData) {
		String givenName = apiData.givenName();
		String familyName = apiData.familyName();
		String fullName = apiData.name();

		if (givenName != null && !givenName.isBlank() && familyName != null && !familyName.isBlank()) {
			return givenName + " " + familyName;
		}
		if (fullName != null && !fullName.isBlank()) {
			return fullName;
		}
		return "";
	}
}
