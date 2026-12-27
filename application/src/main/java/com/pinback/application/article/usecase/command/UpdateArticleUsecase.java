package com.pinback.application.article.usecase.command;

import java.util.Objects;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.pinback.application.article.dto.command.ArticleUpdateCommand;
import com.pinback.application.article.port.out.ArticleGetServicePort;
import com.pinback.application.category.port.out.CategoryGetServicePort;
import com.pinback.application.common.exception.MemoLengthLimitException;
import com.pinback.application.notification.event.ArticleReminderChangedEvent;
import com.pinback.domain.article.entity.Article;
import com.pinback.domain.category.entity.Category;
import com.pinback.domain.user.entity.User;
import com.pinback.shared.util.TextUtil;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
@Transactional
public class UpdateArticleUsecase {

	private static final long MEMO_LIMIT_LENGTH = 500;

	private final ArticleGetServicePort articleGetService;
	private final CategoryGetServicePort getCategoryPort;
	private final ApplicationEventPublisher eventPublisher;

	public void updateArticle(User user, long articleId, ArticleUpdateCommand command) {
		validateMemoLength(command.memo());

		Article article = articleGetService.findByUserAndId(user, articleId);
		boolean remindTimeChanged = !Objects.equals(article.getRemindAt(), command.remindTime());

		Category category = getCategoryPort.getCategoryAndUser(command.categoryId(), user);
		article.update(command.memo(), category, command.remindTime());

		if (remindTimeChanged) {
			eventPublisher.publishEvent(new ArticleReminderChangedEvent(articleId, user.getId()));
		}
	}

	private void validateMemoLength(String memo) {
		if (TextUtil.countGraphemeClusters(memo) > MEMO_LIMIT_LENGTH) {
			throw new MemoLengthLimitException();
		}
	}
}
