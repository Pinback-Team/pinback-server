package com.pinback.application.auth.usecase;

import java.time.Duration;
import java.time.LocalTime;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.pinback.application.auth.dto.SignUpCommand;
import com.pinback.application.auth.dto.SignUpCommandV3;
import com.pinback.application.auth.dto.SignUpResponse;
import com.pinback.application.auth.dto.SignUpResponseV3;
import com.pinback.application.auth.service.JwtProvider;
import com.pinback.application.common.exception.InvalidTokenException;
import com.pinback.application.config.ProfileImageConfig;
import com.pinback.application.google.dto.response.GoogleLoginResponse;
import com.pinback.application.google.dto.response.GoogleLoginResponseV3;
import com.pinback.application.notification.usecase.command.SavePushSubscriptionUsecase;
import com.pinback.application.user.port.out.UserGetServicePort;
import com.pinback.application.user.port.out.UserSaveServicePort;
import com.pinback.application.user.port.out.UserUpdateServicePort;
import com.pinback.application.user.port.out.UserValidateServicePort;
import com.pinback.application.user.usecase.UserOAuthUsecase;
import com.pinback.domain.common.enums.Job;
import com.pinback.domain.user.entity.User;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuthUsecase {
	private static final String REDIS_REFRESH_TOKEN_PREFIX = "RT:";

	private final UserValidateServicePort userValidateServicePort;
	private final UserSaveServicePort userSaveServicePort;
	private final JwtProvider jwtProvider;

	private final SavePushSubscriptionUsecase savePushSubscriptionPort;
	private final UserGetServicePort userGetServicePort;
	private final UserUpdateServicePort userUpdateServicePort;
	private final UserOAuthUsecase userOAuthUsecase;
	private final ProfileImageConfig profileImageConfig;
	private final StringRedisTemplate stringRedisTemplate;

	@Value("${jwt.refreshExpirationPeriod}")
	private long refreshTokenExpirationPeriod;

	@Transactional
	public SignUpResponse signUp(SignUpCommand signUpCommand) {
		userValidateServicePort.validateDuplicateEmail(signUpCommand.email());

		User user = userSaveServicePort.save(User.create(signUpCommand.email(), signUpCommand.remindDefault()));
		String accessToken = jwtProvider.createAccessToken(user.getId());

		savePushSubscriptionPort.savePushSubscription(user, signUpCommand.fcmToken());

		return SignUpResponse.from(accessToken);
	}

	// 외부 I/O 동안 DB 커넥션을 점유하지 않도록 저장마다 별도 트랜잭션을 사용한다.
	public GoogleLoginResponse getInfoAndToken(String email, String pictureUrl, String name) {
		User existingUser = userGetServicePort.findUserByEmail(email);
		User updatedUser = existingUser == null ? null : applyMissingUserInfo(existingUser, pictureUrl, name);
		if (updatedUser == null) {
			User savedUser = saveNewGoogleUser(email, pictureUrl, name);
			return savedUser == null ? null : GoogleLoginResponse.tempLogin(savedUser.getId(), savedUser.getEmail());
		}

		if (updatedUser.getRemindDefault() != null && updatedUser.getProfileImage() != null) {
			log.info("기존 사용자 로그인 성공: User ID {}", updatedUser.getId());
			String accessToken = jwtProvider.createAccessToken(updatedUser.getId());
			return GoogleLoginResponse.loggedIn(updatedUser.getId(), updatedUser.getEmail(), accessToken);
		}

		log.info("기존 사용자 - 온보딩 미완료 유저 처리: User ID {}", updatedUser.getId());
		return GoogleLoginResponse.tempLogin(updatedUser.getId(), updatedUser.getEmail());
	}

	@Transactional
	public SignUpResponse signUpV2(SignUpCommand signUpCommand) {
		User user = userGetServicePort.findByEmail(signUpCommand.email());
		String accessToken = jwtProvider.createAccessToken(user.getId());
		userUpdateServicePort.updateRemindDefault(user.getId(), signUpCommand.remindDefault());

		savePushSubscriptionPort.savePushSubscription(user, signUpCommand.fcmToken());
		String profileImage = matchingProfileImage(signUpCommand.remindDefault());
		userUpdateServicePort.updateProfileImage(user.getId(), profileImage);

		return SignUpResponse.from(accessToken);
	}

	@Transactional
	public SignUpResponseV3 signUpV3(SignUpCommandV3 signUpCommand) {
		User user = userGetServicePort.findByEmail(signUpCommand.email());
		String accessToken = jwtProvider.createAccessToken(user.getId());
		String refreshToken = jwtProvider.createRefreshToken(user.getId());
		saveRefreshTokenToRedis(user.getId(), refreshToken);
		userUpdateServicePort.updateRemindDefault(user.getId(), signUpCommand.remindDefault());

		savePushSubscriptionPort.savePushSubscription(user, signUpCommand.fcmToken());
		String profileImage = matchingProfileImage(signUpCommand.remindDefault());
		userUpdateServicePort.updateProfileImage(user.getId(), profileImage);

		Job job = Job.from(signUpCommand.job());
		userUpdateServicePort.updateJob(user.getId(), job);

		return SignUpResponseV3.from(accessToken, refreshToken);
	}

	// 외부 I/O 동안 DB 커넥션을 점유하지 않도록 저장마다 별도 트랜잭션을 사용한다.
	public GoogleLoginResponseV3 getInfoAndTokenV3(String email, String pictureUrl, String name) {
		User existingUser = userGetServicePort.findUserByEmail(email);
		User updatedUser = existingUser == null ? null : applyMissingUserInfo(existingUser, pictureUrl, name);
		if (updatedUser == null) {
			User savedUser = saveNewGoogleUser(email, pictureUrl, name);
			return savedUser == null ? null : GoogleLoginResponseV3.tempLogin(savedUser.getId(), savedUser.getEmail());
		}

		if (updatedUser.getRemindDefault() != null && updatedUser.getProfileImage() != null) {
			log.info("기존 사용자 로그인 성공: User ID {}", updatedUser.getId());
			String accessToken = jwtProvider.createAccessToken(updatedUser.getId());
			String refreshToken = jwtProvider.createRefreshToken(updatedUser.getId());
			saveRefreshTokenToRedis(updatedUser.getId(), refreshToken);

			String jobRole = updatedUser.hasJob() ? updatedUser.getJob().getValue() : null;
			return GoogleLoginResponseV3.loggedIn(updatedUser.hasJob(), jobRole, updatedUser.getId(),
				updatedUser.getEmail(), accessToken, refreshToken);
		}

		log.info("기존 사용자 - 온보딩 미완료 유저 처리: User ID {}", updatedUser.getId());
		return GoogleLoginResponseV3.tempLogin(updatedUser.getId(), updatedUser.getEmail());
	}

	@Transactional
	public SignUpResponseV3 getNewToken(String refreshToken) {
		UUID userId = jwtProvider.getUserIdFromToken(refreshToken);

		String redisKey = REDIS_REFRESH_TOKEN_PREFIX + userId.toString();
		String savedToken = stringRedisTemplate.opsForValue().get(redisKey);
		if (savedToken == null || !savedToken.equals(refreshToken)) {
			stringRedisTemplate.delete(redisKey);
			throw new InvalidTokenException();
		}

		String newAccessToken = jwtProvider.createAccessToken(userId);
		String newRefreshToken = jwtProvider.createRefreshToken(userId);

		saveRefreshTokenToRedis(userId, newRefreshToken);

		return SignUpResponseV3.from(newAccessToken, newRefreshToken);
	}

	private User applyMissingUserInfo(User existingUser, String pictureUrl, String name) {
		boolean nameUpdated = existingUser.getUsername() == null && name != null;
		if (nameUpdated) {
			existingUser.updateName(name);
		}

		boolean imageUpdateNeeded = existingUser.getGoogleProfileImage() == null && pictureUrl != null;
		if (imageUpdateNeeded) {
			String s3Url = userOAuthUsecase.saveProfileImage(existingUser.getId(), pictureUrl);
			if (s3Url != null) {
				existingUser.updateGoogleProfileImage(s3Url);
			}
		}

		return imageUpdateNeeded || nameUpdated ? userUpdateServicePort.updateUser(existingUser) : existingUser;
	}

	private User saveNewGoogleUser(String email, String pictureUrl, String name) {
		log.info("신규 유저 - 임시 유저 생성");
		User savedUser = userSaveServicePort.saveUser(User.createTempUser(email, name));
		if (savedUser == null) {
			return null;
		}

		String s3Url = userOAuthUsecase.saveProfileImage(savedUser.getId(), pictureUrl);
		if (s3Url != null) {
			savedUser.updateGoogleProfileImage(s3Url);
			userUpdateServicePort.updateUser(savedUser);
		}
		return savedUser;
	}

	private String matchingProfileImage(LocalTime remindDefault) {
		final LocalTime MORNING_TIME = LocalTime.of(9, 0);
		final LocalTime EVENING_TIME = LocalTime.of(20, 0);

		if (remindDefault.equals(MORNING_TIME)) {
			return "IMAGE1";
		} else if (remindDefault.equals(EVENING_TIME)) {
			return "IMAGE2";
		} else {
			return "IMAGE3";
		}
	}

	private void saveRefreshTokenToRedis(UUID userId, String refreshToken) {
		stringRedisTemplate.opsForValue().set(
			"RT:" + userId.toString(),
			refreshToken,
			Duration.ofMillis(refreshTokenExpirationPeriod)
		);
	}
}
