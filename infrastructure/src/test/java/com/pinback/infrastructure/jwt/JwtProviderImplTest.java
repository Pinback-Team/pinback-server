package com.pinback.infrastructure.jwt;

import static org.assertj.core.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Function;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class JwtProviderImplTest {

	private static final int THREADS = 16;
	private static final int TOKENS_PER_THREAD = 200;

	private final JwtProviderImpl jwtProvider = new JwtProviderImpl(
		"test-secret-key-for-jwt-provider-concurrency-test", 60_000L, 120_000L, "pinback-test");

	@DisplayName("액세스 토큰에는 요청한 사용자 id가 담긴다.")
	@Test
	void createAccessTokenTest() {
		//given
		UUID userId = UUID.randomUUID();

		//when
		String token = jwtProvider.createAccessToken(userId);

		//then
		assertThat(jwtProvider.validateToken(token)).isTrue();
		assertThat(jwtProvider.getUserIdFromToken(token)).isEqualTo(userId);
	}

	@DisplayName("여러 스레드가 동시에 액세스 토큰을 만들어도 각 토큰에는 자기 사용자 id가 담긴다.")
	@Test
	void createAccessTokenConcurrentlyTest() throws Exception {
		assertThat(countMismatchedTokens(jwtProvider::createAccessToken)).isZero();
	}

	@DisplayName("여러 스레드가 동시에 리프레시 토큰을 만들어도 각 토큰에는 자기 사용자 id가 담긴다.")
	@Test
	void createRefreshTokenConcurrentlyTest() throws Exception {
		assertThat(countMismatchedTokens(jwtProvider::createRefreshToken)).isZero();
	}

	private int countMismatchedTokens(Function<UUID, String> tokenCreator) throws Exception {
		ExecutorService executor = Executors.newFixedThreadPool(THREADS);
		CountDownLatch start = new CountDownLatch(1);
		try {
			List<Future<Integer>> results = new ArrayList<>();
			for (int i = 0; i < THREADS; i++) {
				Callable<Integer> task = () -> {
					start.await();
					int mismatched = 0;
					for (int j = 0; j < TOKENS_PER_THREAD; j++) {
						UUID userId = UUID.randomUUID();
						String token = tokenCreator.apply(userId);
						if (!userId.equals(jwtProvider.getUserIdFromToken(token))) {
							mismatched++;
						}
					}
					return mismatched;
				};
				results.add(executor.submit(task));
			}
			start.countDown();

			int total = 0;
			for (Future<Integer> result : results) {
				total += result.get();
			}
			return total;
		} finally {
			executor.shutdownNow();
		}
	}
}
