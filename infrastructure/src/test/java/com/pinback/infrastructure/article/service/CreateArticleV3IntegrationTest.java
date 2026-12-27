package com.pinback.infrastructure.article.service;

import static com.pinback.infrastructure.fixture.TestFixture.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.pinback.application.article.dto.command.ArticleCreateCommand;
import com.pinback.application.article.dto.response.ArticleMetadataResponse;
import com.pinback.application.article.usecase.command.ArticleWithMetadataSaver;
import com.pinback.application.article.usecase.command.CreateArticleUsecase;
import com.pinback.application.category.usecase.query.GetCategoryUsecase;
import com.pinback.application.common.exception.ArticleAlreadyExistException;
import com.pinback.application.notification.event.ArticleReminderChangedEvent;
import com.pinback.application.notification.event.ArticleReminderChangedListener;
import com.pinback.application.notification.port.out.NotificationServicePort;
import com.pinback.application.notification.port.out.PushSubscriptionGetServicePort;
import com.pinback.application.test.port.out.ArticleMetadataPort;
import com.pinback.domain.article.entity.Article;
import com.pinback.domain.category.entity.Category;
import com.pinback.domain.user.entity.User;
import com.pinback.infrastructure.ServiceTest;
import com.pinback.infrastructure.article.repository.ArticleRepository;
import com.pinback.infrastructure.category.repository.CategoryRepository;
import com.pinback.infrastructure.category.service.CategoryGetService;
import com.pinback.infrastructure.user.repository.UserRepository;
import com.zaxxer.hikari.HikariDataSource;

@Import({CreateArticleUsecase.class, ArticleWithMetadataSaver.class, ArticleGetService.class,
	ArticleSaveService.class, GetCategoryUsecase.class, CategoryGetService.class, ArticleReminderChangedListener.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@RecordApplicationEvents
class CreateArticleV3IntegrationTest extends ServiceTest {

	private static final String URL = "https://example.com/post";

	@Autowired
	private CreateArticleUsecase createArticleUsecase;
	@Autowired
	private UserRepository userRepository;
	@Autowired
	private CategoryRepository categoryRepository;
	@Autowired
	private ArticleRepository articleRepository;
	@Autowired
	private DataSource dataSource;
	@Autowired
	private ApplicationEvents events;
	@Autowired
	private ApplicationEventPublisher eventPublisher;
	@Autowired
	private PlatformTransactionManager transactionManager;

	@MockitoBean
	private ArticleMetadataPort articleMetadataPort;
	@MockitoBean
	private PushSubscriptionGetServicePort pushSubscriptionGetService;
	@MockitoBean
	private NotificationServicePort notificationService;

	private User user;
	private Category category;

	@BeforeEach
	void setUp() {
		user = userRepository.save(user());
		category = categoryRepository.save(category(user));
	}

	@DisplayName("외부 메타데이터 조회 중에는 트랜잭션이 없고 DB 커넥션을 잡고 있지 않다")
	@Test
	void extractMetadata_RunsWithoutTransactionAndConnection() throws Exception {
		// given
		HikariDataSource hikari = dataSource.unwrap(HikariDataSource.class);
		AtomicBoolean txActiveDuringFetch = new AtomicBoolean(true);
		AtomicInteger activeConnectionsDuringFetch = new AtomicInteger(-1);
		when(articleMetadataPort.extractMetadata(URL)).thenAnswer(invocation -> {
			txActiveDuringFetch.set(TransactionSynchronizationManager.isActualTransactionActive());
			activeConnectionsDuringFetch.set(hikari.getHikariPoolMXBean().getActiveConnections());
			return ArticleMetadataResponse.of("제목", "https://cdn.example.com/thumb.png");
		});

		// when
		createArticleUsecase.createArticleV3(user, command(null));

		// then
		assertThat(txActiveDuringFetch.get()).isFalse();
		assertThat(activeConnectionsDuringFetch.get()).isZero();
		assertThat(articleRepository.existsByUserAndUrl(user, URL)).isTrue();
	}

	@DisplayName("이미 저장한 URL이면 외부 메타데이터 조회 없이 예외가 발생한다")
	@Test
	void duplicateUrl_ThrowsWithoutExternalCall() {
		// given
		articleRepository.save(article(user, URL, category));

		// when & then
		assertThatThrownBy(() -> createArticleUsecase.createArticleV3(user, command(null)))
			.isInstanceOf(ArticleAlreadyExistException.class);
		verifyNoInteractions(articleMetadataPort);
		assertThat(events.stream(ArticleReminderChangedEvent.class)).isEmpty();
	}

	@DisplayName("외부 메타데이터 조회 중에 같은 URL이 저장되면 저장 직전 재검사로 예외가 발생한다")
	@Test
	void urlSavedDuringExternalCall_ThrowsOnRecheck() {
		// given
		when(articleMetadataPort.extractMetadata(URL)).thenAnswer(invocation -> {
			articleRepository.save(article(user, URL, category));
			return ArticleMetadataResponse.of("제목", "https://cdn.example.com/thumb.png");
		});

		// when & then
		assertThatThrownBy(() -> createArticleUsecase.createArticleV3(user, command(LocalDateTime.now().plusDays(1))))
			.isInstanceOf(ArticleAlreadyExistException.class);

		List<Article> saved = articleRepository.findAll().stream()
			.filter(article -> article.getUrl().equals(URL))
			.toList();
		assertThat(saved).hasSize(1);
		assertThat(saved.get(0).getTitle()).isNull();
		assertThat(events.stream(ArticleReminderChangedEvent.class)).isEmpty();
	}

	@DisplayName("정상 저장 시 제목과 썸네일이 저장되고 리마인드 변경 이벤트를 발행한다")
	@Test
	void createArticleV3_SavesMetadataAndPublishesEvent() {
		// given
		when(articleMetadataPort.extractMetadata(URL))
			.thenReturn(ArticleMetadataResponse.of("제목", "https://cdn.example.com/thumb.png"));

		// when
		createArticleUsecase.createArticleV3(user, command(LocalDateTime.now().plusDays(1)));

		// then
		Article saved = articleRepository.findArticleByUserAndUrl(user, URL).orElseThrow();
		assertThat(saved.getTitle()).isEqualTo("제목");
		assertThat(saved.getThumbnail()).isEqualTo("https://cdn.example.com/thumb.png");
		assertThat(events.stream(ArticleReminderChangedEvent.class))
			.containsExactly(new ArticleReminderChangedEvent(saved.getId(), user.getId()));
	}

	@DisplayName("리마인드 동기화는 롤백 때 실행하지 않고 커밋 후 새 읽기 트랜잭션에서 실행한다")
	@Test
	void reminderReconciliationRunsOnlyAfterCommit() {
		TransactionTemplate tx = new TransactionTemplate(transactionManager);
		LocalDateTime remindAt = LocalDateTime.now().plusDays(1).withNano(0);

		tx.executeWithoutResult(status -> {
			saveReminderAndPublishEvent(remindAt);
			verifyNoInteractions(notificationService);
			status.setRollbackOnly();
		});
		verifyNoInteractions(notificationService);
		assertThat(articleRepository.existsByUserAndUrl(user, URL)).isFalse();

		when(pushSubscriptionGetService.findByUser(any(User.class))).thenAnswer(invocation -> {
			assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
			assertThat(TransactionSynchronizationManager.isCurrentTransactionReadOnly()).isTrue();
			return pushSubscription(user);
		});
		Long savedId = tx.execute(status -> {
			long articleId = saveReminderAndPublishEvent(remindAt);
			verifyNoInteractions(notificationService);
			return articleId;
		});

		var order = inOrder(notificationService);
		order.verify(notificationService).cancelArticleReminder(savedId, user.getId());
		order.verify(notificationService).scheduleArticleReminder(
			argThat(article -> savedId.equals(article.getId()) && remindAt.equals(article.getRemindAt())),
			argThat(owner -> user.getId().equals(owner.getId())), eq("testToken"));
	}

	private long saveReminderAndPublishEvent(LocalDateTime remindAt) {
		Article article = article(user, URL, category);
		article.update("메모", category, remindAt);
		long articleId = articleRepository.save(article).getId();
		eventPublisher.publishEvent(new ArticleReminderChangedEvent(articleId, user.getId()));
		return articleId;
	}

	private ArticleCreateCommand command(LocalDateTime remindTime) {
		return new ArticleCreateCommand(URL, category.getId(), "메모", remindTime);
	}
}