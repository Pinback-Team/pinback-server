package com.pinback.infrastructure.config.google;

import static org.assertj.core.api.Assertions.*;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import com.sun.net.httpserver.HttpServer;

class GoogleConfigTest {

	private HttpServer server;
	private ExecutorService executor;

	@BeforeEach
	void setUp() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		executor = Executors.newCachedThreadPool();
		server.setExecutor(executor);
		server.createContext("/hang", exchange -> {
			try {
				Thread.sleep(10_000);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			exchange.close();
		});
		server.start();
	}

	@AfterEach
	void tearDown() throws InterruptedException {
		server.stop(0);
		executor.shutdownNow();
		assertThat(executor.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
	}

	@DisplayName("구글 호출 클라이언트는 연결 2초, 읽기 3초 타임아웃을 쓴다")
	@Test
	void usesConnectAndReadTimeouts() {
		assertThat(GoogleConfig.CONNECT_TIMEOUT).hasSeconds(2);
		assertThat(GoogleConfig.READ_TIMEOUT).hasSeconds(3);
	}

	@DisplayName("응답이 없으면 읽기 타임아웃에 끊고 요청 스레드를 돌려준다")
	@Test
	void stopsWaitingWhenServerDoesNotRespond() {
		// given
		RestClient client = GoogleConfig.createGoogleRestClient();
		String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/hang";
		long start = System.nanoTime();

		// when / then
		assertThatThrownBy(() -> client.get().uri(url).retrieve().body(String.class))
			.isInstanceOf(ResourceAccessException.class);
		long elapsedMillis = (System.nanoTime() - start) / 1_000_000;
		assertThat(elapsedMillis).isBetween(2_900L, 5_000L);
	}
}
