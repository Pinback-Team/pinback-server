package com.pinback.application.article.usecase.command;

import java.time.LocalDateTime;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.pinback.application.article.dto.command.ArticleCreateCommand;
import com.pinback.application.article.dto.response.ArticleMetadataResponse;
import com.pinback.application.article.port.in.CreateArticlePort;
import com.pinback.application.article.port.out.ArticleGetServicePort;
import com.pinback.application.article.port.out.ArticleSaveServicePort;
import com.pinback.application.category.usecase.query.GetCategoryUsecase;
import com.pinback.application.common.exception.ArticleAlreadyExistException;
import com.pinback.application.common.exception.MemoLengthLimitException;
import com.pinback.application.notification.port.in.GetPushSubscriptionPort;
import com.pinback.application.notification.port.in.ScheduleArticleReminderPort;
import com.pinback.application.test.port.out.ArticleMetadataPort;
import com.pinback.domain.article.entity.Article;
import com.pinback.domain.category.entity.Category;
import com.pinback.domain.notification.entity.PushSubscription;
import com.pinback.domain.user.entity.User;
import com.pinback.shared.util.TextUtil;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@RequiredArgsConstructor
public class CreateArticleUsecase implements CreateArticlePort {

	private static final long MEMO_LIMIT_LENGTH = 500;

	private final ArticleGetServicePort articleGetService;
	private final ArticleSaveServicePort articleSaveService;

	private final GetCategoryUsecase getCategoryPort;

	private final GetPushSubscriptionPort getPushSubscription;
	private final ScheduleArticleReminderPort scheduleArticleReminder;

	private final ArticleMetadataPort articleMetadataPort;
	private final ArticleWithMetadataSaver articleWithMetadataSaver;

	@Override
	@Transactional
	public void createArticle(User user, ArticleCreateCommand command) {
		validateArticleCreation(user, command);

		Category category = getCategoryPort.getCategoryAndUser(command.categoryId(), user);
		Article article = Article.create(command.url(), command.memo(), user, category, command.remindTime());
		Article savedArticle = articleSaveService.save(article);

		scheduleReminderIfNeeded(savedArticle, user, command.remindTime());
	}

	/**
	 * 외부 메타데이터 조회(최대 수 초) 동안 트랜잭션과 DB 커넥션을 잡지 않도록 이 메서드에는 트랜잭션을 두지 않는다.
	 * NOT_SUPPORTED로 두면 첫 중복 검사에서 만든 EntityManager가 메서드 끝까지 묶여 커넥션을 계속 점유한다.
	 */
	@Override
	public void createArticleV3(User user, ArticleCreateCommand command) {
		// 1. url 중복, 메모 길이 검증 (중복이면 외부 호출 없이 거절)
		validateArticleCreation(user, command);

		// 2. 메타데이터 가져오기 (외부 호출, 트랜잭션 밖)
		ArticleMetadataResponse metadata = articleMetadataPort.extractMetadata(command.url());

		log.info("title: {}, thumbnail: {}", metadata.title(), metadata.thumbnailUrl());

		// 3. 아티클 저장, 리마인드 예약 (짧은 쓰기 트랜잭션)
		articleWithMetadataSaver.save(user, command, metadata);
	}

	private void validateArticleCreation(User user, ArticleCreateCommand command) {
		if (articleGetService.checkExistsByUserAndUrl(user, command.url())) {
			throw new ArticleAlreadyExistException();
		}

		if (TextUtil.countGraphemeClusters(command.memo()) > MEMO_LIMIT_LENGTH) {
			throw new MemoLengthLimitException();
		}
	}

	private void scheduleReminderIfNeeded(Article article, User user, LocalDateTime remindTime) {
		if (remindTime != null && !remindTime.isBefore(LocalDateTime.now())) {
			PushSubscription subscriptionInfo = getPushSubscription.findPushSubscription(user);
			scheduleArticleReminder.schedule(article, user, subscriptionInfo.getToken());
		}
	}
}
