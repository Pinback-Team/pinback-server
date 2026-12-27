package com.pinback.infrastructure.redis;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Profile;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;

import com.pinback.domain.article.entity.Article;
import com.pinback.infrastructure.article.repository.ArticleRepository;
import com.pinback.infrastructure.firebase.FcmService;
import com.pinback.infrastructure.redis.dto.NotificationData;

import lombok.extern.slf4j.Slf4j;

@Component
@Profile("!test")
@Slf4j
public class NotificationExpirationListener implements MessageListener {

	private static final String NOTIFICATION_PREFIX = "notification:";
	private static final String NOTIFICATION_PREFIX_DATA = "notification:data:";
	private final RedisTemplate<String, Object> objectRedisTemplate;
	private final FcmService fcmService;
	private final ArticleRepository articleRepository;

	public NotificationExpirationListener(
		@Qualifier("objectRedisTemplate") RedisTemplate<String, Object> objectRedisTemplate,
		FcmService fcmService,
		ArticleRepository articleRepository
	) {
		this.objectRedisTemplate = objectRedisTemplate;
		this.fcmService = fcmService;
		this.articleRepository = articleRepository;
	}

	@Override
	public void onMessage(Message message, byte[] pattern) {
		String expiredKey = new String(message.getBody(), StandardCharsets.UTF_8);
		if (!expiredKey.startsWith(NOTIFICATION_PREFIX) || expiredKey.startsWith(NOTIFICATION_PREFIX_DATA)) {
			return;
		}

		try {
			String notificationId = expiredKey.substring(NOTIFICATION_PREFIX.length());
			String dataKey = NOTIFICATION_PREFIX_DATA + notificationId;
			NotificationData remainingData = (NotificationData)objectRedisTemplate.opsForValue().get(dataKey);

			if (remainingData == null) {
				log.warn("TTL 만료 이벤트 수신했으나 데이터 없음 (이미 삭제됨): notificationId={}", notificationId);
				return;
			}

			Article article = articleRepository.findById(remainingData.getArticleId()).orElse(null);
			LocalDateTime scheduledTime = remainingData.getScheduledTime();
			if (article == null || scheduledTime == null || !scheduledTime.equals(article.getRemindAt())) {
				log.info("TTL 만료 무시: notificationId={}, 사유={}", notificationId,
					article == null ? "아티클 없음" : "리마인드 시각 불일치");
				// 시각이 다르면 같은 키에 새 예약이 이미 쓰였을 수 있으므로 data 키는 지우지 않는다.
				if (article == null) {
					objectRedisTemplate.delete(dataKey);
				}
				return;
			}

			// 늦게 도착한 만료 이벤트가 같은 키의 새 예약을 먼저 읽을 수 있다.
			if (scheduledTime.isAfter(LocalDateTime.now()) && notificationId.indexOf(':') == notificationId.lastIndexOf(':')) {
				log.info("TTL 만료 무시: notificationId={}, 사유=새 예약의 만료 시각 전", notificationId);
				return;
			}

			log.info("TTL 만료 알림 감지: notificationId={}, articleId={}, userId={}, " +
					"scheduledTime={}, url=\"{}\"",
				notificationId,
				remainingData.getArticleId(),
				remainingData.getUserId(),
				remainingData.getScheduledTime(),
				remainingData.getUrl());

			fcmService.sendNotification(remainingData.getFcmToken(), remainingData.getUrl());

			objectRedisTemplate.delete(dataKey);
			log.info("TTL 만료로 알림 자동 삭제: notificationId={}", notificationId);

		} catch (Exception e) {
			log.error("TTL 만료 이벤트 처리 중 오류 발생: expiredKey={}, error={}",
				expiredKey, e.getMessage(), e);
		}
	}
}
