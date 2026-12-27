package com.pinback.application.notification.event;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;

import com.pinback.application.ApplicationTestBase;
import com.pinback.application.article.port.out.ArticleGetServicePort;
import com.pinback.application.notification.port.out.NotificationServicePort;
import com.pinback.application.notification.port.out.PushSubscriptionGetServicePort;
import com.pinback.domain.article.entity.Article;
import com.pinback.domain.notification.entity.PushSubscription;
import com.pinback.domain.user.entity.User;

class ArticleReminderChangedListenerTest extends ApplicationTestBase {

	private final ArticleReminderChangedEvent event = new ArticleReminderChangedEvent(42L, UUID.randomUUID());

	@Mock
	private ArticleGetServicePort articles;
	@Mock
	private NotificationServicePort notifications;
	@Mock
	private PushSubscriptionGetServicePort subscriptions;
	@Mock
	private User user;
	@Mock
	private Article article;
	@InjectMocks
	private ArticleReminderChangedListener listener;

	@Test
	void cancelsThenSchedulesUsingCurrentArticle() {
		stubFutureArticle();
		var subscription = mock(PushSubscription.class);
		when(subscriptions.findByUser(user)).thenReturn(subscription);
		when(subscription.getToken()).thenReturn("testToken");

		listener.reconcile(event);

		InOrder order = inOrder(notifications, articles);
		order.verify(notifications).cancelArticleReminder(event.articleId(), event.userId());
		order.verify(articles).findOptionalById(event.articleId());
		order.verify(notifications).scheduleArticleReminder(article, user, "testToken");
	}

	@Test
	void cancelsWhenArticleWasDeleted() {
		listener.reconcile(event);

		verifyCancellationOnly();
		verifyNoInteractions(subscriptions);
	}

	@Test
	void cancelsWhenSubscriptionIsMissing() {
		stubFutureArticle();

		assertThatCode(() -> listener.reconcile(event)).doesNotThrowAnyException();

		verify(subscriptions).findByUser(user);
		verifyCancellationOnly();
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {" "})
	void cancelsWhenTokenIsBlank(String token) {
		stubFutureArticle();
		var subscription = mock(PushSubscription.class);
		when(subscriptions.findByUser(user)).thenReturn(subscription);
		when(subscription.getToken()).thenReturn(token);

		listener.reconcile(event);

		verifyCancellationOnly();
	}

	@Test
	void cancelsWhenReminderIsInThePast() {
		when(articles.findOptionalById(event.articleId())).thenReturn(Optional.of(article));
		when(article.getRemindAt()).thenReturn(LocalDateTime.now().minusDays(1));

		listener.reconcile(event);

		verifyCancellationOnly();
		verifyNoInteractions(subscriptions);
	}

	@Test
	void cancelsWhenReminderWasCleared() {
		when(articles.findOptionalById(event.articleId())).thenReturn(Optional.of(article));

		listener.reconcile(event);

		verifyCancellationOnly();
		verifyNoInteractions(subscriptions);
	}

	@Test
	void absorbsNotificationFailure() {
		doThrow(new IllegalStateException("Redis unavailable"))
			.when(notifications).cancelArticleReminder(event.articleId(), event.userId());

		assertThatCode(() -> listener.reconcile(event)).doesNotThrowAnyException();
	}

	private void stubFutureArticle() {
		when(articles.findOptionalById(event.articleId())).thenReturn(Optional.of(article));
		when(article.getRemindAt()).thenReturn(LocalDateTime.now().plusDays(1));
		when(article.getUser()).thenReturn(user);
	}

	private void verifyCancellationOnly() {
		verify(notifications).cancelArticleReminder(event.articleId(), event.userId());
		verifyNoMoreInteractions(notifications);
	}
}
