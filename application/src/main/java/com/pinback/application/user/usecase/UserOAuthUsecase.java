package com.pinback.application.user.usecase;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.Objects;
import java.util.UUID;

import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import com.pinback.application.common.exception.GoogleProfileImageMissingException;
import com.pinback.application.common.exception.S3UploadException;
import com.pinback.application.s3.port.out.S3StorageServicePort;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@RequiredArgsConstructor
public class UserOAuthUsecase {
	private static final String DEFAULT_CONTENT_TYPE = "image/jpeg";
	// 기존 WebClient의 응답 버퍼 기본 한도(256KB)와 같게 유지한다. 넘으면 업로드하지 않는다.
	static final int MAX_IMAGE_BYTES = 256 * 1024;
	private final S3StorageServicePort s3StorageService;
	private final RestClient googleRestClient;

	/**
	 * Google URL에서 이미지를 다운로드하여 S3에 업로드하고, S3 URL을 반환한다.
	 */
	public String saveProfileImage(UUID userId, String imageUrl) {
		if (imageUrl == null || imageUrl.isBlank()) {
			log.warn("Google 이미지 URL 누락. 사용자 생성 취소.");
			throw new GoogleProfileImageMissingException();
		}

		try {
			DownloadedImage image = googleRestClient.get()
				.uri(imageUrl)
				.exchange((request, response) -> {
					if (response.getStatusCode().isError()) {
						throw new S3UploadException();
					}
					try (InputStream body = response.getBody()) {
						return new DownloadedImage(body.readNBytes(MAX_IMAGE_BYTES + 1),
							response.getHeaders().getContentType());
					}
				});

			byte[] imageBytes = image.bytes();
			if (imageBytes.length == 0) {
				log.warn("이미지 다운로드 실패: 유효한 데이터 획득 실패.");
				throw new S3UploadException();
			}
			if (imageBytes.length > MAX_IMAGE_BYTES) {
				log.warn("이미지 다운로드 실패: {}바이트 한도 초과.", MAX_IMAGE_BYTES);
				throw new S3UploadException();
			}

			MediaType responseContentType = image.contentType();
			String contentType = responseContentType == null ? DEFAULT_CONTENT_TYPE : responseContentType.toString();
			try (ByteArrayInputStream inputStream = new ByteArrayInputStream(imageBytes)) {
				return Objects.requireNonNull(s3StorageService.uploadProfileImage(
					inputStream, imageBytes.length, contentType, userId
				));
			}
		} catch (Exception e) {
			log.error("Google 이미지 다운로드 또는 S3 업로드 실패. User ID: {}", userId, e);
			throw new S3UploadException();
		}
	}

	private record DownloadedImage(byte[] bytes, MediaType contentType) {
	}
}
