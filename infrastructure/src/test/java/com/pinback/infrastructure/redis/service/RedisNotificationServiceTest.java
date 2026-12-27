package com.pinback.infrastructure.redis.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import com.pinback.domain.article.entity.Article;
import com.pinback.domain.user.entity.User;
import com.pinback.infrastructure.redis.dto.NotificationData;

@ExtendWith(MockitoExtension.class)
class RedisNotificationServiceTest {

	@Mock
	private RedisTemplate<String, Object> redis;
	@Mock
	private ValueOperations<String, Object> values;

	@Test
	void reschedulingOverwritesFixedKeysWithMillisecondTtl() {
		RedisNotificationService service = new RedisNotificationService(redis);
		User user = mock(User.class);
		Article article = mock(Article.class);
		UUID userId = UUID.randomUUID();
		LocalDateTime remindAt = LocalDateTime.now().plusSeconds(30).plusNanos(750_000_000);
		when(user.getId()).thenReturn(userId);
		when(article.getId()).thenReturn(42L);
		when(article.getRemindAt()).thenReturn(remindAt);
		when(redis.opsForValue()).thenReturn(values);

		LocalDateTime before = LocalDateTime.now();
		service.scheduleArticleReminder(article, user, "token");
		service.scheduleArticleReminder(article, user, "new-token");
		LocalDateTime after = LocalDateTime.now();

		ArgumentCaptor<Duration> ttl = ArgumentCaptor.forClass(Duration.class);
		ArgumentCaptor<Duration> dataTtl = ArgumentCaptor.forClass(Duration.class);
		ArgumentCaptor<NotificationData> data = ArgumentCaptor.forClass(NotificationData.class);
		verify(values, times(2)).set(eq("notification:42:" + userId), data.capture(), ttl.capture());
		verify(values, times(2)).set(eq("notification:data:42:" + userId), any(), dataTtl.capture());
		assertThat(data.getValue().getFcmToken()).isEqualTo("new-token");
		for (int i = 0; i < ttl.getAllValues().size(); i++) {
			long millis = ttl.getAllValues().get(i).toMillis();
			assertThat(millis).isBetween(Duration.between(after, remindAt).toMillis(),
				Duration.between(before, remindAt).toMillis() + 1);
			assertThat(dataTtl.getAllValues().get(i)).isEqualTo(ttl.getAllValues().get(i).plusSeconds(100000));
		}
	}

	@Test
	void cancellationDeletesOnlyTheTwoFixedKeysWithoutScanning() {
		UUID userId = UUID.randomUUID();

		new RedisNotificationService(redis).cancelArticleReminder(42L, userId);

		verify(redis).delete("notification:42:" + userId);
		verify(redis).delete("notification:data:42:" + userId);
		verifyNoMoreInteractions(redis);
	}
}
