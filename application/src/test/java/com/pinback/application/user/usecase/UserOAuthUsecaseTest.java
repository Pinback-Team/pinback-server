package com.pinback.application.user.usecase;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import com.pinback.application.common.exception.GoogleProfileImageMissingException;
import com.pinback.application.common.exception.S3UploadException;
import com.pinback.application.fixture.LocalHttpStub;
import com.pinback.application.s3.port.out.S3StorageServicePort;

class UserOAuthUsecaseTest {
	private static final UUID USER_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");
	private static final String IMAGE_PATH = "/profile";
	private static final String STORED_URL = "https://storage.example.test/profile.jpg";
	private static final byte[] IMAGE = {(byte)0x89, 0x50, 0x4e, 0x47};

	private LocalHttpStub http;
	private S3StorageServicePort storage;
	private UserOAuthUsecase usecase;

	@BeforeEach
	void setUp() throws IOException {
		http = new LocalHttpStub();
		storage = mock(S3StorageServicePort.class);
		usecase = new UserOAuthUsecase(storage, http.restClient());
	}

	@AfterEach
	void tearDown() {
		http.close();
	}

	@DisplayName("다운로드한 바이트와 사용자 ID로 업로드하고 저장소가 반환한 URL을 돌려준다")
	@Test
	void uploadsDownloadedImage() {
		// given
		http.respond(IMAGE_PATH, 200, "image/png", IMAGE);
		stubUpload("image/png");

		// when
		String result = usecase.saveProfileImage(USER_ID, http.url(IMAGE_PATH));

		// then
		assertThat(result).isEqualTo(STORED_URL);
		assertThat(http.requests()).singleElement().satisfies(request -> {
			assertThat(request.method()).isEqualTo("GET");
			assertThat(request.path()).isEqualTo(IMAGE_PATH);
		});
		verify(storage).uploadProfileImage(any(InputStream.class), eq((long)IMAGE.length), eq("image/png"), eq(USER_ID));
	}

	@DisplayName("이미지가 256KB이면 업로드하고, 256KB를 넘으면 업로드하지 않고 S3 업로드 예외를 반환한다")
	@ParameterizedTest(name = "{0}바이트, 업로드={1}")
	@CsvSource({"262144, true", "262145, false"})
	void limitsImageSizeTo256Kb(int size, boolean uploaded) {
		// given
		http.respond(IMAGE_PATH, 200, "image/png", new byte[size]);
		when(storage.uploadProfileImage(any(InputStream.class), eq((long)size), eq("image/png"), eq(USER_ID)))
			.thenReturn(STORED_URL);

		// when / then
		if (uploaded) {
			assertThat(usecase.saveProfileImage(USER_ID, http.url(IMAGE_PATH))).isEqualTo(STORED_URL);
			verify(storage).uploadProfileImage(any(InputStream.class), eq((long)size), eq("image/png"), eq(USER_ID));
		} else {
			assertThatThrownBy(() -> usecase.saveProfileImage(USER_ID, http.url(IMAGE_PATH)))
				.isExactlyInstanceOf(S3UploadException.class);
			verifyNoInteractions(storage);
		}
	}

	@DisplayName("다운로드 응답에 Content-Type이 없으면 image/jpeg로 업로드한다")
	@Test
	void usesJpegWhenContentTypeIsMissing() {
		// given
		http.respond(IMAGE_PATH, 200, null, IMAGE);
		stubUpload("image/jpeg");

		// when / then
		assertThat(usecase.saveProfileImage(USER_ID, http.url(IMAGE_PATH))).isEqualTo(STORED_URL);
		verify(storage).uploadProfileImage(any(InputStream.class), eq((long)IMAGE.length), eq("image/jpeg"), eq(USER_ID));
	}

	@DisplayName("다운로드 응답이 404면 업로드하지 않고 S3 업로드 예외를 반환한다")
	@Test
	void mapsNotFoundToUploadException() {
		// given
		http.respond(IMAGE_PATH, 404, null, new byte[0]);

		// when / then
		assertUploadFailure(http.url(IMAGE_PATH));
		assertThat(http.requests()).extracting(LocalHttpStub.Request::path).containsExactly(IMAGE_PATH);
	}

	@DisplayName("로컬 이미지 서버에 연결할 수 없으면 업로드하지 않고 S3 업로드 예외를 반환한다")
	@Test
	void mapsConnectionRefusalToUploadException() throws IOException {
		// given: 로컬 서버의 주소를 얻은 뒤 서버를 종료한다.
		String imageUrl;
		try (LocalHttpStub stopped = new LocalHttpStub()) {
			imageUrl = stopped.url(IMAGE_PATH);
		}

		// when / then
		assertUploadFailure(imageUrl);
	}

	@DisplayName("다운로드에 성공해도 본문이 비어 있으면 업로드하지 않고 S3 업로드 예외를 반환한다")
	@Test
	void mapsEmptyImageToUploadException() {
		// given
		http.respond(IMAGE_PATH, 200, "image/png", new byte[0]);

		// when / then
		assertUploadFailure(http.url(IMAGE_PATH));
	}

	@DisplayName("이미지 URL이 없으면 호출 시 프로필 이미지 누락 예외를 던진다")
	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = " ")
	void rejectsMissingUrlOnCall(String imageUrl) {
		// when / then
		assertThatThrownBy(() -> usecase.saveProfileImage(USER_ID, imageUrl))
			.isExactlyInstanceOf(GoogleProfileImageMissingException.class);
		verifyNoInteractions(storage);
	}

	private void stubUpload(String contentType) {
		when(storage.uploadProfileImage(any(InputStream.class), eq((long)IMAGE.length), eq(contentType), eq(USER_ID)))
			.thenAnswer(invocation -> {
				InputStream stream = invocation.getArgument(0);
				assertThat(stream.readAllBytes()).containsExactly(IMAGE);
				return STORED_URL;
			});
	}

	private void assertUploadFailure(String url) {
		assertThatThrownBy(() -> usecase.saveProfileImage(USER_ID, url))
			.isExactlyInstanceOf(S3UploadException.class);
		verifyNoInteractions(storage);
	}
}
