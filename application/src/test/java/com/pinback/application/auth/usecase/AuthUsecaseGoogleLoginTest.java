package com.pinback.application.auth.usecase;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.Duration;
import java.time.LocalTime;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;

import com.pinback.application.auth.service.JwtProvider;
import com.pinback.application.common.exception.S3UploadException;
import com.pinback.application.config.ProfileImageConfig;
import com.pinback.application.google.dto.response.GoogleLoginResponse;
import com.pinback.application.notification.port.in.SavePushSubscriptionPort;
import com.pinback.application.user.port.out.UserGetServicePort;
import com.pinback.application.user.port.out.UserSaveServicePort;
import com.pinback.application.user.port.out.UserUpdateServicePort;
import com.pinback.application.user.port.out.UserValidateServicePort;
import com.pinback.application.user.usecase.UserOAuthUsecase;
import com.pinback.domain.user.entity.User;

import reactor.core.publisher.Mono;

@ExtendWith(MockitoExtension.class)
class AuthUsecaseGoogleLoginTest {
	private static final Duration TIMEOUT = Duration.ofSeconds(5);
	private static final UUID USER_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");
	private static final String EMAIL = "reader@example.test";
	private static final String PICTURE_URL = "https://images.example.test/profile";
	private static final String GOOGLE_NAME = "Google Reader";
	private static final String EXISTING_NAME = "Existing Reader";
	private static final String EXISTING_GOOGLE_IMAGE = "https://storage.example.test/existing.jpg";
	private static final String STORED_IMAGE = "https://storage.example.test/new.jpg";
	private static final String ACCESS_TOKEN = "app-access";

	@Mock
	private UserValidateServicePort userValidateServicePort;
	@Mock
	private UserSaveServicePort userSaveServicePort;
	@Mock
	private JwtProvider jwtProvider;
	@Mock
	private SavePushSubscriptionPort savePushSubscriptionPort;
	@Mock
	private UserGetServicePort userGetServicePort;
	@Mock
	private UserUpdateServicePort userUpdateServicePort;
	@Mock
	private UserOAuthUsecase userOAuthUsecase;
	@Mock
	private ProfileImageConfig profileImageConfig;
	@Mock
	private StringRedisTemplate stringRedisTemplate;
	@InjectMocks
	private AuthUsecase usecase;

	@DisplayName("온보딩을 마친 기존 사용자는 정보 갱신 없이 일반 로그인 응답과 토큰을 받는다")
	@Test
	void logsInOnboardedUser() {
		// given
		User existing = user(LocalTime.of(9, 0), "IMAGE1", EXISTING_NAME, EXISTING_GOOGLE_IMAGE);
		when(userGetServicePort.findUserByEmail(EMAIL)).thenReturn(Mono.just(existing));
		when(jwtProvider.createAccessToken(USER_ID)).thenReturn(ACCESS_TOKEN);

		// when / then
		assertThat(logIn()).isEqualTo(new GoogleLoginResponse(true, USER_ID, EMAIL, ACCESS_TOKEN));
		verify(jwtProvider).createAccessToken(USER_ID);
		verifyNoInteractions(userSaveServicePort, userUpdateServicePort, userOAuthUsecase);
	}

	@DisplayName("기존 사용자의 알림 시간 또는 기본 프로필 이미지가 없으면 토큰 없이 임시 로그인한다")
	@ParameterizedTest(name = "알림 시간 있음={0}, 기본 프로필 이미지 있음={1}")
	@CsvSource({"true, false", "false, true", "false, false"})
	void temporarilyLogsInIncompleteUser(boolean hasReminder, boolean hasProfile) {
		// given
		User existing = user(hasReminder ? LocalTime.of(9, 0) : null, hasProfile ? "IMAGE1" : null,
			EXISTING_NAME, EXISTING_GOOGLE_IMAGE);
		when(userGetServicePort.findUserByEmail(EMAIL)).thenReturn(Mono.just(existing));

		// when / then
		assertThat(logIn()).isEqualTo(new GoogleLoginResponse(false, USER_ID, EMAIL, null));
		verifyNoInteractions(jwtProvider, userSaveServicePort, userUpdateServicePort, userOAuthUsecase);
	}

	@DisplayName("기존 사용자의 누락된 이름과 구글 이미지만 보완한 뒤 갱신하고 로그인한다")
	@ParameterizedTest(name = "이름 누락={0}, 구글 이미지 누락={1}")
	@CsvSource({"true, false", "false, true", "true, true"})
	void fillsMissingUserInfo(boolean missingName, boolean missingImage) {
		// given
		User existing = user(LocalTime.of(9, 0), "IMAGE1", missingName ? null : EXISTING_NAME,
			missingImage ? null : EXISTING_GOOGLE_IMAGE);
		when(userGetServicePort.findUserByEmail(EMAIL)).thenReturn(Mono.just(existing));
		if (missingImage) {
			when(userOAuthUsecase.saveProfileImage(USER_ID, PICTURE_URL)).thenReturn(Mono.just(STORED_IMAGE));
		}
		AtomicBoolean updateSubscribed = new AtomicBoolean(false);
		when(userUpdateServicePort.updateUser(existing)).thenReturn(Mono.fromSupplier(() -> {
			assertThat(existing.getUsername()).isEqualTo(missingName ? GOOGLE_NAME : EXISTING_NAME);
			assertThat(existing.getGoogleProfileImage()).isEqualTo(missingImage ? STORED_IMAGE : EXISTING_GOOGLE_IMAGE);
			assertThat(existing.getProfileImage()).isEqualTo("IMAGE1");
			updateSubscribed.set(true);
			return existing;
		}));
		when(jwtProvider.createAccessToken(USER_ID)).thenReturn(ACCESS_TOKEN);

		// when / then
		assertThat(logIn()).isEqualTo(new GoogleLoginResponse(true, USER_ID, EMAIL, ACCESS_TOKEN));
		assertThat(updateSubscribed).isTrue();
		InOrder order = inOrder(userOAuthUsecase, userUpdateServicePort, jwtProvider);
		if (missingImage) {
			order.verify(userOAuthUsecase).saveProfileImage(USER_ID, PICTURE_URL);
		} else {
			verifyNoInteractions(userOAuthUsecase);
		}
		order.verify(userUpdateServicePort).updateUser(existing);
		order.verify(jwtProvider).createAccessToken(USER_ID);
		verifyNoInteractions(userSaveServicePort);
	}

	@DisplayName("기존 사용자의 이름과 구글 이미지가 없더라도 보완할 값이 없으면 갱신하지 않는다")
	@Test
	void skipsUpdateWhenGoogleInfoIsUnavailable() {
		// given
		User existing = user(null, null, null, null);
		when(userGetServicePort.findUserByEmail(EMAIL)).thenReturn(Mono.just(existing));

		// when / then
		assertThat(usecase.getInfoAndToken(EMAIL, null, null).block(TIMEOUT))
			.isEqualTo(new GoogleLoginResponse(false, USER_ID, EMAIL, null));
		verifyNoInteractions(jwtProvider, userSaveServicePort, userUpdateServicePort, userOAuthUsecase);
	}

	@DisplayName("신규 사용자는 임시 저장, 이미지 저장, 사용자 갱신 순으로 처리하고 임시 로그인한다")
	@Test
	void savesNewUserWithProfileImage() {
		// given
		User saved = stubNewUser();
		when(userOAuthUsecase.saveProfileImage(USER_ID, PICTURE_URL)).thenReturn(Mono.just(STORED_IMAGE));
		AtomicBoolean updateSubscribed = new AtomicBoolean(false);
		when(userUpdateServicePort.updateUser(saved)).thenAnswer(invocation -> Mono.fromSupplier(() -> {
			assertThat(saved.getGoogleProfileImage()).isEqualTo(STORED_IMAGE);
			assertThat(saved.getProfileImage()).isNull();
			updateSubscribed.set(true);
			return saved;
		}));

		// when / then
		assertThat(logIn()).isEqualTo(new GoogleLoginResponse(false, USER_ID, EMAIL, null));
		assertThat(updateSubscribed).isTrue();
		InOrder order = inOrder(userGetServicePort, userSaveServicePort, userOAuthUsecase, userUpdateServicePort);
		order.verify(userGetServicePort).findUserByEmail(EMAIL);
		order.verify(userSaveServicePort).saveUser(any(User.class));
		order.verify(userOAuthUsecase).saveProfileImage(USER_ID, PICTURE_URL);
		order.verify(userUpdateServicePort).updateUser(saved);
		verifyNoInteractions(jwtProvider);
	}

	@DisplayName("신규 사용자의 이미지 저장 실패는 임시 사용자를 저장한 뒤 전파되고 갱신과 토큰 발급은 하지 않는다")
	@Test
	void propagatesNewUserProfileImageFailure() {
		// given
		User saved = stubNewUser();
		S3UploadException failure = new S3UploadException();
		when(userOAuthUsecase.saveProfileImage(USER_ID, PICTURE_URL)).thenReturn(Mono.error(failure));

		// when / then
		assertThatThrownBy(this::logIn).isSameAs(failure);
		InOrder order = inOrder(userSaveServicePort, userOAuthUsecase);
		order.verify(userSaveServicePort).saveUser(any(User.class));
		order.verify(userOAuthUsecase).saveProfileImage(USER_ID, PICTURE_URL);
		assertThat(saved.getGoogleProfileImage()).isNull();
		verifyNoInteractions(userUpdateServicePort, jwtProvider);
	}

	@DisplayName("신규 사용자의 이미지 저장이 값 없이 끝나면 갱신 없이 임시 로그인한다")
	@Test
	void temporarilyLogsInNewUserWhenImageSaveIsEmpty() {
		// given
		User saved = stubNewUser();
		when(userOAuthUsecase.saveProfileImage(USER_ID, PICTURE_URL)).thenReturn(Mono.empty());

		// when / then
		assertThat(logIn()).isEqualTo(new GoogleLoginResponse(false, USER_ID, EMAIL, null));
		assertThat(saved.getGoogleProfileImage()).isNull();
		verifyNoInteractions(userUpdateServicePort, jwtProvider);
	}

	private GoogleLoginResponse logIn() {
		return usecase.getInfoAndToken(EMAIL, PICTURE_URL, GOOGLE_NAME).block(TIMEOUT);
	}

	private User stubNewUser() {
		User saved = user(null, null, GOOGLE_NAME, null);
		when(userGetServicePort.findUserByEmail(EMAIL)).thenReturn(Mono.empty());
		when(userSaveServicePort.saveUser(any(User.class))).thenAnswer(invocation -> {
			User temp = invocation.getArgument(0);
			assertThat(temp.getId()).isNull();
			assertThat(temp.getEmail()).isEqualTo(EMAIL);
			assertThat(temp.getUsername()).isEqualTo(GOOGLE_NAME);
			assertThat(temp.getRemindDefault()).isNull();
			assertThat(temp.getProfileImage()).isNull();
			assertThat(temp.getGoogleProfileImage()).isNull();
			return Mono.just(saved);
		});
		return saved;
	}

	private User user(LocalTime reminder, String profileImage, String name, String googleProfileImage) {
		return new User(USER_ID, EMAIL, reminder, 0L, googleProfileImage, name, profileImage, null);
	}
}
