package com.pinback.application.article.usecase.command;

import static com.pinback.application.TestFixture.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.LocalDateTime;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

import com.pinback.application.ApplicationTestBase;
import com.pinback.application.article.dto.command.ArticleCreateCommand;
import com.pinback.application.article.port.out.ArticleGetServicePort;
import com.pinback.application.article.port.out.ArticleSaveServicePort;
import com.pinback.application.category.port.out.CategoryGetServicePort;
import com.pinback.application.common.exception.ArticleAlreadyExistException;
import com.pinback.application.common.exception.MemoLengthLimitException;
import com.pinback.application.notification.event.ArticleReminderChangedEvent;
import com.pinback.domain.article.entity.Article;
import com.pinback.domain.category.entity.Category;
import com.pinback.domain.user.entity.User;

class CreateArticleUsecaseTest extends ApplicationTestBase {

	@Mock
	private ArticleGetServicePort articleGetService;
	@Mock
	private ArticleSaveServicePort articleSaveService;
	@Mock
	private CategoryGetServicePort getCategoryPort;
	@Mock
	private ApplicationEventPublisher eventPublisher;

	@InjectMocks
	private CreateArticleUsecase createArticleUsecase;

	private User user;
	private Category category;
	private Article article;

	@BeforeEach
	void setUp() {
		user = user();
		ReflectionTestUtils.setField(user, "id", UUID.randomUUID());
		category = category(user);
		article = articleWithCategory(user, category);
		ReflectionTestUtils.setField(article, "id", 1L);
	}

	@DisplayName("사용자는 아티클을 생성할 수 있다")
	@Test
	void createArticle_Success() {
		// given
		ArticleCreateCommand command = new ArticleCreateCommand(
			"https://test-url.com",
			1L,
			"테스트 메모",
			LocalDateTime.of(2025, 8, 20, 15, 0)
		);

		when(articleGetService.checkExistsByUserAndUrl(user, command.url())).thenReturn(false);
		when(getCategoryPort.getCategoryAndUser(command.categoryId(), user)).thenReturn(category);
		when(articleSaveService.save(any(Article.class))).thenReturn(article);

		// when
		createArticleUsecase.createArticle(user, command);

		// then
		verify(articleGetService).checkExistsByUserAndUrl(user, command.url());
		verify(getCategoryPort).getCategoryAndUser(command.categoryId(), user);
		verify(articleSaveService).save(any(Article.class));
		verify(eventPublisher).publishEvent(new ArticleReminderChangedEvent(article.getId(), user.getId()));
	}

	@DisplayName("사용자는 중복된 URL로 아티클을 생성할 수 없다")
	@Test
	void createArticle_DuplicateUrl_ThrowsException() {
		// given
		ArticleCreateCommand command = new ArticleCreateCommand(
			"https://existing-url.com",
			1L,
			"새로운 메모",
			LocalDateTime.of(2025, 8, 20, 15, 0)
		);

		when(articleGetService.checkExistsByUserAndUrl(user, command.url())).thenReturn(true);

		// when & then
		assertThatThrownBy(() -> createArticleUsecase.createArticle(user, command))
			.isInstanceOf(ArticleAlreadyExistException.class);

		verify(articleGetService).checkExistsByUserAndUrl(user, command.url());
		verifyNoInteractions(getCategoryPort, articleSaveService, eventPublisher);
	}

	@DisplayName("메모가 500자를 초과하면 예외가 발생한다")
	@Test
	void createArticle_MemoTooLong_ThrowsException() {
		// given
		String longMemo = "a".repeat(501);
		ArticleCreateCommand command = new ArticleCreateCommand(
			"https://test-url.com",
			1L,
			longMemo,
			LocalDateTime.of(2025, 8, 20, 15, 0)
		);

		when(articleGetService.checkExistsByUserAndUrl(user, command.url())).thenReturn(false);

		// when & then
		assertThatThrownBy(() -> createArticleUsecase.createArticle(user, command))
			.isInstanceOf(MemoLengthLimitException.class);

		verify(articleGetService).checkExistsByUserAndUrl(user, command.url());
		verifyNoInteractions(getCategoryPort, articleSaveService, eventPublisher);
	}

	@DisplayName("과거 리마인더 시간으로 생성하면 변경 이벤트를 발행한다")
	@Test
	void createArticle_PastRemindTime_PublishesEvent() {
		// given
		ArticleCreateCommand command = new ArticleCreateCommand(
			"https://test-url.com",
			1L,
			"테스트 메모",
			LocalDateTime.of(2020, 1, 1, 12, 0)
		);

		when(articleGetService.checkExistsByUserAndUrl(user, command.url())).thenReturn(false);
		when(getCategoryPort.getCategoryAndUser(command.categoryId(), user)).thenReturn(category);
		when(articleSaveService.save(any(Article.class))).thenReturn(article);

		// when
		createArticleUsecase.createArticle(user, command);

		// then
		verify(articleGetService).checkExistsByUserAndUrl(user, command.url());
		verify(getCategoryPort).getCategoryAndUser(command.categoryId(), user);
		verify(articleSaveService).save(any(Article.class));
		verify(eventPublisher).publishEvent(new ArticleReminderChangedEvent(article.getId(), user.getId()));
	}

	@DisplayName("리마인더 시간 없이 생성해도 변경 이벤트를 발행한다")
	@Test
	void createArticle_NullRemindTime_PublishesEvent() {
		// given
		ArticleCreateCommand command = new ArticleCreateCommand(
			"https://test-url.com",
			1L,
			"테스트 메모",
			null
		);

		when(articleGetService.checkExistsByUserAndUrl(user, command.url())).thenReturn(false);
		when(getCategoryPort.getCategoryAndUser(command.categoryId(), user)).thenReturn(category);
		when(articleSaveService.save(any(Article.class))).thenReturn(article);

		// when
		createArticleUsecase.createArticle(user, command);

		// then
		verify(articleGetService).checkExistsByUserAndUrl(user, command.url());
		verify(getCategoryPort).getCategoryAndUser(command.categoryId(), user);
		verify(articleSaveService).save(any(Article.class));
		verify(eventPublisher).publishEvent(new ArticleReminderChangedEvent(article.getId(), user.getId()));
	}
}