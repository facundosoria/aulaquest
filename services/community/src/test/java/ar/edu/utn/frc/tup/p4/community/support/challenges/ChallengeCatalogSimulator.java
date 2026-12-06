package ar.edu.utn.frc.tup.p4.community.support.challenges;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Servidor HTTP embebido que simula las respuestas del catálogo remoto
 * de desafíos (tpi-engine-challenge) detrás del gateway.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.CloseResource"})
public class ChallengeCatalogSimulator implements AutoCloseable {

    private static final String BASE_PATH = "/api/engine-challenge/challenges/";

    private final HttpServer server;
    private final int port;
    private final Map<UUID, MockResponse> stubs = new ConcurrentHashMap<>();
    private final Map<UUID, AtomicInteger> requestCounts = new ConcurrentHashMap<>();
    private final List<RecordedRequest> recordedRequests = new CopyOnWriteArrayList<>();
    private final AtomicBoolean globalServerError = new AtomicBoolean(false);

    /**
     * Registro inmutable de una petición HTTP recibida.
     *
     * @param method método HTTP
     * @param path ruta completa invocada
     * @param authorization cabecera Authorization recibida
     * @param traceparent cabecera traceparent recibida
     * @param requestId cabecera X-Request-Id recibida
     */
    public record RecordedRequest(
            String method,
            String path,
            String authorization,
            String traceparent,
            String requestId
    ) { }

    private record MockResponse(int statusCode, String responseBody) { }

    public ChallengeCatalogSimulator() {
        try {
            this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            this.port = this.server.getAddress().getPort();
            this.server.createContext(BASE_PATH, new ChallengeHandler());
            this.server.setExecutor(null);
        } catch (final IOException e) {
            throw new IllegalStateException("No se pudo iniciar el servidor simulador de catálogo", e);
        }
    }

    public void start() {
        server.start();
    }

    public void stop() {
        server.stop(0);
    }

    @Override
    public void close() {
        stop();
    }

    public void reset() {
        stubs.clear();
        requestCounts.clear();
        recordedRequests.clear();
        globalServerError.set(false);
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + port;
    }

    public int port() {
        return port;
    }

    public void stubChallenge(final UUID challengeId, final int statusCode, final String responseBody) {
        stubs.put(challengeId, new MockResponse(statusCode, responseBody));
    }

    public void stubPublished(final UUID challengeId) {
        stubStatus(challengeId, "PUBLISHED");
    }

    public void stubStatus(final UUID challengeId, final String status) {
        final String body = String.format("""
                {
                  "id": "%s",
                  "status": "%s",
                  "current_version": 1,
                  "type": "PRACTICAL"
                }
                """, challengeId, status);
        stubChallenge(challengeId, 200, body);
    }

    public void stubNotFound(final UUID challengeId) {
        final String body = String.format("""
                {
                  "type": "https://tpi.utn.frc/errors/not-found",
                  "title": "Challenge not found",
                  "status": 404,
                  "detail": "Challenge %s not found in catalog"
                }
                """, challengeId);
        stubChallenge(challengeId, 404, body);
    }

    public void stubServerError(final UUID challengeId) {
        stubChallenge(challengeId, 500, "{\"status\":500,\"title\":\"Internal Server Error\"}");
    }

    public void setGlobalServerError(final boolean enabled) {
        globalServerError.set(enabled);
    }

    public int getRequestCount(final UUID challengeId) {
        final AtomicInteger count = requestCounts.get(challengeId);
        return count == null ? 0 : count.get();
    }

    public int getTotalRequestCount() {
        return recordedRequests.size();
    }

    public List<RecordedRequest> getRecordedRequests() {
        return Collections.unmodifiableList(recordedRequests);
    }

    private class ChallengeHandler implements HttpHandler {
        @Override
        public void handle(final HttpExchange exchange) throws IOException {
            final String method = exchange.getRequestMethod();
            final String path = exchange.getRequestURI().getPath();
            final String auth = exchange.getRequestHeaders().getFirst("Authorization");
            final String traceparent = exchange.getRequestHeaders().getFirst("traceparent");
            final String requestId = exchange.getRequestHeaders().getFirst("X-Request-Id");

            recordedRequests.add(new RecordedRequest(method, path, auth, traceparent, requestId));

            if (globalServerError.get()) {
                sendResponse(exchange, 500, "{\"status\":500,\"title\":\"Global Catalog Fault\"}");
                return;
            }

            final String idString = path.substring(BASE_PATH.length());
            UUID challengeId = null;
            try {
                challengeId = UUID.fromString(idString);
                requestCounts.computeIfAbsent(challengeId, k -> new AtomicInteger(0)).incrementAndGet();
            } catch (final IllegalArgumentException e) {
                sendResponse(exchange, 400, "{\"status\":400,\"title\":\"Invalid UUID\"}");
                return;
            }

            final MockResponse mockResponse = stubs.get(challengeId);
            if (mockResponse != null) {
                sendResponse(exchange, mockResponse.statusCode(), mockResponse.responseBody());
            } else {
                sendResponse(exchange, 404, "{\"status\":404,\"title\":\"Not Found\"}");
            }
        }

        private void sendResponse(final HttpExchange exchange, final int code, final String body)
                throws IOException {
            final byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(code, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        }
    }
}
