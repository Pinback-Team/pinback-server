package com.pinback.application.article.usecase.command;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.pinback.application.article.dto.AcornCollectResult;
import com.pinback.application.article.dto.response.ReadArticleResponse;
import com.pinback.application.article.dto.response.ReadRemindArticleResponse;
import com.pinback.application.article.port.in.UpdateArticleStatusPort;
import com.pinback.application.article.port.out.ArticleGetServicePort;
import com.pinback.application.user.usecase.command.ManageAcornUsecase;
import com.pinback.domain.article.entity.Article;
import com.pinback.domain.user.entity.User;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional
public class UpdateArticleStatusUsecase implements UpdateArticleStatusPort {

	private final ArticleGetServicePort articleGetService;
	private final ManageAcornUsecase manageAcornPort;

	@Override
	public ReadArticleResponse updateArticleStatus(User user, long articleId) {
		Article article = articleGetService.findByUserAndId(user, articleId);

		int currentAcorns = manageAcornPort.getCurrentAcorns(user.getId());
		log.info("수집하기 전 도토리 수: {}", currentAcorns);

		if (!article.isRead()) {
			article.markAsRead();
			AcornCollectResult result = manageAcornPort.tryCollectAcorns(user);
			return ReadArticleResponse.of(result.finalAcornCount(), result.isCollected());
		}

		return ReadArticleResponse.of(currentAcorns, false);
	}

	@Override
	public ReadRemindArticleResponse updateRemindArticleStatus(User user, long articleId) {
		Article article = articleGetService.findByUserAndId(user, articleId);
		int currentAcorns = manageAcornPort.getCurrentAcorns(user.getId());
		log.info("수집하기 전 도토리 수: {}", currentAcorns);

		if (!article.isReadAfterRemind()) {
			article.markAsReadAfterRemind();
			AcornCollectResult result = manageAcornPort.tryCollectAcorns(user);
			return ReadRemindArticleResponse.of(article.isReadAfterRemind(), result.finalAcornCount(),
				result.isCollected());
		}
		return ReadRemindArticleResponse.of(article.isReadAfterRemind(), currentAcorns, false);
	}
}
