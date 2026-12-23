package com.pinback.application.article.usecase.command;

import java.time.LocalDateTime;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.pinback.application.article.dto.command.ArticleCreateCommand;
import com.pinback.application.article.dto.response.ArticleMetadataResponse;
import com.pinback.application.article.port.out.ArticleGetServicePort;
import com.pinback.application.article.port.out.ArticleSaveServicePort;
import com.pinback.application.category.port.out.CategoryGetServicePort;
import com.pinback.application.common.exception.ArticleAlreadyExistException;
import com.pinback.application.notification.usecase.command.ScheduleArticleReminderUsecase;
import com.pinback.application.notification.usecase.query.GetPushSubscriptionUsecase;
import com.pinback.domain.article.entity.Article;
import com.pinback.domain.category.entity.Category;
import com.pinback.domain.notification.entity.PushSubscription;
import com.pinback.domain.user.entity.User;

import lombok.RequiredArgsConstructor;

/**
 * 메타데이터를 가져온 뒤의 저장 단계만 짧은 쓰기 트랜잭션으로 실행한다.
 * 외부 호출은 이 빈 밖(트랜잭션 없음)에서 끝낸 상태로 들어온다.
 */
@Component
@RequiredArgsConstructor
public class ArticleWithMetadataSaver {

	private final ArticleGetServicePort articleGetService;
	private final ArticleSaveServicePort articleSaveService;

	private final CategoryGetServicePort getCategoryPort;

	private final GetPushSubscriptionUsecase getPushSubscription;
	private final ScheduleArticleReminderUsecase scheduleArticleReminder;

	@Transactional
	public void save(User user, ArticleCreateCommand command, ArticleMetadataResponse metadata) {
		// 외부 호출 동안 같은 URL이 저장됐을 수 있어 한 번 더 확인
		if (articleGetService.checkExistsByUserAndUrl(user, command.url())) {
			throw new ArticleAlreadyExistException();
		}

		Category category = getCategoryPort.getCategoryAndUser(command.categoryId(), user);
		Article article = Article.createWithMetaData(command.url(), command.memo(), user, category,
			command.remindTime(), metadata.title(), metadata.thumbnailUrl());
		Article savedArticle = articleSaveService.save(article);
		scheduleReminderIfNeeded(savedArticle, user, command.remindTime());
	}

	private void scheduleReminderIfNeeded(Article article, User user, LocalDateTime remindTime) {
		if (remindTime != null && !remindTime.isBefore(LocalDateTime.now())) {
			PushSubscription subscriptionInfo = getPushSubscription.findPushSubscription(user);
			scheduleArticleReminder.schedule(article, user, subscriptionInfo.getToken());
		}
	}
}
