package com.pinback.infrastructure.redis;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.data.redis.connection.DefaultMessage;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import com.pinback.domain.article.entity.Article;
import com.pinback.infrastructure.article.repository.ArticleRepository;
import com.pinback.infrastructure.firebase.FcmService;
import com.pinback.infrastructure.redis.dto.NotificationData;

@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
class NotificationExpirationListenerTest {

	private static final long ARTICLE_ID = 42L;
	private static final UUID USER_ID = UUID.fromString("b628f851-d9a0-43e9-8b7c-d704437afaff");
	private static final String NOTIFICATION_ID = ARTICLE_ID + ":" + USER_ID;
	private static final String DATA_PREFIX = "notification:data:";
	private static final LocalDateTime SCHEDULED_TIME = LocalDateTime.of(2025, 12, 1, 15, 10);

	@Mock
	private RedisTemplate<String, Object> redis;
	@Mock
	private ValueOperations<String, Object> values;
	@Mock
	private FcmService fcm;
	@Mock
	private ArticleRepository articles;

	private NotificationExpirationListener listener;

	@BeforeEach
	void setUp() {
		listener = new NotificationExpirationListener(redis, fcm, articles);
		when(redis.opsForValue()).thenReturn(values);
	}

	@Test
	void skipsDeletedArticleFromLegacyReservation(CapturedOutput output) {
		String legacyId = NOTIFICATION_ID + ":1764601800000";
		stubData(legacyId, SCHEDULED_TIME);

		expire(legacyId);

		verifyNoInteractions(fcm);
		verify(redis).delete(DATA_PREFIX + legacyId);
		assertThat(output).contains("TTL 만료 무시: notificationId=" + legacyId + ", 사유=")
			.doesNotContain("TTL 만료 알림 감지:");
	}

	@Test
	void skipsWhenScheduledTimeNoLongerMatches(CapturedOutput output) {
		stubData(NOTIFICATION_ID, SCHEDULED_TIME);
		stubArticle(SCHEDULED_TIME.plusDays(1));

		expire(NOTIFICATION_ID);

		verifyNoInteractions(fcm);
		verify(redis, never()).delete(DATA_PREFIX + NOTIFICATION_ID);
		assertThat(output).contains("TTL 만료 무시: notificationId=" + NOTIFICATION_ID + ", 사유=")
			.doesNotContain("TTL 만료 알림 감지:");
	}

	@Test
	void sendsWhenArticleAndScheduledTimeMatch(CapturedOutput output) {
		stubData(NOTIFICATION_ID, SCHEDULED_TIME);
		stubArticle(SCHEDULED_TIME);

		expire(NOTIFICATION_ID);

		verify(fcm).sendNotification("token", "https://example.com");
		verify(redis).delete(DATA_PREFIX + NOTIFICATION_ID);
		assertThat(output).contains("TTL 만료 알림 감지: notificationId=" + NOTIFICATION_ID
			+ ", articleId=" + ARTICLE_ID + ", userId=" + USER_ID + ", scheduledTime=" + SCHEDULED_TIME);
	}

	@Test
	void queuedExpirationDoesNotSendOrDeleteFutureReplacement(CapturedOutput output) {
		LocalDateTime future = LocalDateTime.now().plusHours(1);
		stubData(NOTIFICATION_ID, future);
		stubArticle(future);

		expire(NOTIFICATION_ID);

		verifyNoInteractions(fcm);
		verify(redis, never()).delete(DATA_PREFIX + NOTIFICATION_ID);
		assertThat(output).doesNotContain("TTL 만료 알림 감지:");
	}

	private void stubArticle(LocalDateTime remindAt) {
		Article article = mock(Article.class);
		when(article.getRemindAt()).thenReturn(remindAt);
		when(articles.findById(ARTICLE_ID)).thenReturn(Optional.of(article));
	}

	private void stubData(String notificationId, LocalDateTime scheduledTime) {
		when(values.get(DATA_PREFIX + notificationId)).thenReturn(NotificationData.builder()
			.articleId(ARTICLE_ID)
			.userId(USER_ID.toString())
			.url("https://example.com")
			.fcmToken("token")
			.scheduledTime(scheduledTime)
			.build());
	}

	private void expire(String notificationId) {
		listener.onMessage(new DefaultMessage(new byte[0],
			("notification:" + notificationId).getBytes(StandardCharsets.UTF_8)), null);
	}
}
