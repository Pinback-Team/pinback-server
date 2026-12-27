package com.pinback.infrastructure.redis.service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Profile;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import com.pinback.domain.article.entity.Article;
import com.pinback.domain.user.entity.User;
import com.pinback.infrastructure.redis.dto.NotificationData;

import lombok.extern.slf4j.Slf4j;

@Service
@Profile("!test")
@Slf4j
public class RedisNotificationService {

	private static final String NOTIFICATION_PREFIX = "notification:";
	private static final String NOTIFICATION_PREFIX_DATA = "notification:data:";
	private final RedisTemplate<String, Object> objectRedisTemplate;

	public RedisNotificationService(
		@Qualifier("objectRedisTemplate") RedisTemplate<String, Object> objectRedisTemplate) {
		this.objectRedisTemplate = objectRedisTemplate;
	}

	public void scheduleArticleReminder(Article article, User user, String token) {
		try {
			String notificationId = generateNotificationId(article.getId(), user.getId());
			String notificationKey = NOTIFICATION_PREFIX + notificationId;
			String notificationDataKey = NOTIFICATION_PREFIX_DATA + notificationId;

			NotificationData notificationData = createNotificationData(article, user, token, article.getRemindAt());

			Duration remaining = Duration.between(LocalDateTime.now(), article.getRemindAt());
			if (!remaining.isPositive()) {
				return;
			}
			// 밀리초 미만을 올림해 예약 시각 전에 만료되지 않도록 한다.
			Duration ttl = Duration.ofMillis(remaining.plusNanos(999_999).toMillis());
			objectRedisTemplate.opsForValue().set(notificationDataKey, notificationData, ttl.plusSeconds(100000));
			objectRedisTemplate.opsForValue().set(notificationKey, notificationData, ttl);

			log.info("Article 알림 예약 완료: articleId={}, userId={}, notificationId={}, remindTime={}, ttlMillis={}",
				article.getId(), user.getId(), notificationId, article.getRemindAt(), ttl.toMillis());
		} catch (Exception e) {
			log.error("Article 알림 예약 실패: articleId={}, userId={}, remindTime={}",
				article.getId(), user.getId(), article.getRemindAt(), e);
		}
	}

	public void cancelArticleReminder(Long articleId, UUID userId) {
		try {
			// 이전 형식의 키는 자연 만료되며 만료 리스너가 DB의 리마인드 시각을 확인한다.
			String notificationId = generateNotificationId(articleId, userId);
			boolean reservationDeleted = Boolean.TRUE.equals(
				objectRedisTemplate.delete(NOTIFICATION_PREFIX + notificationId));
			boolean dataDeleted = Boolean.TRUE.equals(
				objectRedisTemplate.delete(NOTIFICATION_PREFIX_DATA + notificationId));
			int deletedCount = (reservationDeleted ? 1 : 0) + (dataDeleted ? 1 : 0);

			if (deletedCount > 0) {
				log.info("Article 알림 취소 완료: articleId={}, userId={}, 삭제된 키 수={}",
					articleId, userId, deletedCount);
			} else {
				log.debug("취소할 알림이 없습니다: articleId={}, userId={}", articleId, userId);
			}
		} catch (Exception e) {
			log.error("Article 알림 취소 실패: articleId={}, userId={}", articleId, userId, e);
		}
	}

	private NotificationData createNotificationData(Article article, User user, String token, LocalDateTime remindAt) {
		return NotificationData.builder()
			.articleId(article.getId())
			.url(article.getUrl())
			.userId(user.getId().toString())
			.fcmToken(token)
			.scheduledTime(remindAt)
			.createdAt(LocalDateTime.now())
			.build();
	}

	private String generateNotificationId(Long articleId, UUID userId) {
		return articleId + ":" + userId;
	}
}
