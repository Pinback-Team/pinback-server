package com.pinback.application.article.usecase.command;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.pinback.application.article.port.out.ArticleDeleteServicePort;
import com.pinback.application.article.port.out.ArticleGetServicePort;
import com.pinback.application.common.exception.ArticleNotOwnedException;
import com.pinback.application.notification.event.ArticleReminderChangedEvent;
import com.pinback.domain.article.entity.Article;
import com.pinback.domain.user.entity.User;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
@Transactional
public class DeleteArticleUsecase {

	private final ArticleGetServicePort articleGetService;
	private final ArticleDeleteServicePort articleDeleteService;
	private final ApplicationEventPublisher eventPublisher;

	public void deleteArticle(User user, long articleId) {
		Article article = articleGetService.findById(articleId);
		validateOwnership(article, user);
		articleDeleteService.delete(article);
		eventPublisher.publishEvent(new ArticleReminderChangedEvent(articleId, user.getId()));
	}

	private void validateOwnership(Article article, User user) {
		if (!article.getUser().getId().equals(user.getId())) {
			throw new ArticleNotOwnedException();
		}
	}
}
