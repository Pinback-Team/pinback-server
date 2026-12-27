package com.pinback.application.notification.event;

import java.time.LocalDateTime;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import com.pinback.application.article.port.out.ArticleGetServicePort;
import com.pinback.application.notification.port.out.NotificationServicePort;
import com.pinback.application.notification.port.out.PushSubscriptionGetServicePort;
import com.pinback.domain.article.entity.Article;
import com.pinback.domain.notification.entity.PushSubscription;
import com.pinback.domain.user.entity.User;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Component
@RequiredArgsConstructor
public class ArticleReminderChangedListener {

	private final ArticleGetServicePort articleGetService;
	private final NotificationServicePort notificationService;
	private final PushSubscriptionGetServicePort pushSubscriptionGetService;

	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
	@Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
	public void reconcile(ArticleReminderChangedEvent event) {
		try {
			notificationService.cancelArticleReminder(event.articleId(), event.userId());

			Article article = articleGetService.findOptionalById(event.articleId()).orElse(null);
			if (article == null) {
				return;
			}
			LocalDateTime remindAt = article.getRemindAt();
			if (remindAt == null || !remindAt.isAfter(LocalDateTime.now())) {
				return;
			}

			User user = article.getUser();
			PushSubscription subscription = pushSubscriptionGetService.findByUser(user);
			String token = subscription == null ? null : subscription.getToken();
			if (token == null || token.isBlank()) {
				log.warn("아티클 알림 예약 건너뜀: articleId={}, userId={}, 사유=푸시 구독 토큰 없음",
					event.articleId(), event.userId());
				return;
			}

			notificationService.scheduleArticleReminder(article, user, token);
		} catch (Exception e) {
			log.error("아티클 알림 동기화 실패: articleId={}, userId={}", event.articleId(), event.userId(), e);
		}
	}
}
