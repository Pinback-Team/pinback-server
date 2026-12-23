package com.pinback.application.fixture;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import com.sun.net.httpserver.HttpServer;

public final class LocalHttpStub implements AutoCloseable {
	private final HttpServer server;
	private final Queue<Request> requests = new ConcurrentLinkedQueue<>();

	public LocalHttpStub() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.start();
	}

	public String url(String path) {
		return "http://127.0.0.1:" + server.getAddress().getPort() + path;
	}

	public RestClient restClient() {
		return RestClient.builder()
			.requestFactory(new JdkClientHttpRequestFactory())
			.build();
	}

	public void respond(String path, int status, String contentType, byte[] body) {
		server.createContext(path, exchange -> {
			try (exchange) {
				requests.add(new Request(exchange.getRequestMethod(), exchange.getRequestURI().toString(),
					exchange.getRequestHeaders().getFirst("Content-Type"),
					exchange.getRequestHeaders().getFirst("Authorization"),
					new String(exchange.getRequestBody().readAllBytes(), UTF_8)));
				if (contentType != null) {
					exchange.getResponseHeaders().set("Content-Type", contentType);
				}
				exchange.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
				if (body.length > 0) {
					exchange.getResponseBody().write(body);
				}
			}
		});
	}

	public List<Request> requests() {
		return List.copyOf(requests);
	}

	@Override
	public void close() {
		server.stop(0);
	}

	public record Request(String method, String path, String contentType, String authorization, String body) {
	}
}
