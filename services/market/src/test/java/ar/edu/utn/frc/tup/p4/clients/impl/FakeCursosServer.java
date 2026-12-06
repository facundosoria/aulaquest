package ar.edu.utn.frc.tup.p4.clients.impl;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.extension.AfterAllCallback;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Stand-in for Cursos behind the Gateway (US-5202 T01): a JDK {@link HttpServer} on a free local port. Register it
 * with {@code @RegisterExtension}: on an instance field it is started before and stopped after every test; on a
 * {@code static} field it is started once per class (so a {@code @DynamicPropertySource} can read its port, which a
 * cached Spring context reads only once) and every test only resets the reply, the delay and the captured
 * requests. It answers every path with the configured reply and captures what it receives, so tests assert the wire
 * contract and never the internals of the client. It proves nothing about {@code aud}, scope or the real Cursos
 * contract.
 *
 * <p>The server runs on a cached thread pool: the JDK default executor is single-threaded, so a delayed reply
 * would block every other request of the test.</p>
 */
public final class FakeCursosServer
        implements BeforeAllCallback, AfterAllCallback, BeforeEachCallback, AfterEachCallback {

    /**
     * What the fake saw of one request. The query is kept raw, to assert percent-encoding.
     *
     * @param method        HTTP method
     * @param path          raw request path
     * @param query         raw query string, or {@code null} when there is none
     * @param authorization value of {@code Authorization}, or {@code null} when absent
     * @param accept        value of {@code Accept}, or {@code null} when absent
     */
    public record CapturedRequest(String method, String path, String query, String authorization, String accept) {
    }

    /**
     * Reply the fake sends.
     *
     * @param status      HTTP status
     * @param contentType value of {@code Content-Type}, or {@code null} for none
     * @param body        response body, may be empty
     * @param location    value of {@code Location}, or {@code null} for none
     * @param delay       wait before this reply, or {@code null} to use the global {@code delay(Duration)}
     * @param headers     extra response headers; {@code withHeader} sets exactly one, replacing the whole map
     * @param missingBytes bytes the {@code Content-Length} promises beyond the body; the fake writes the body and no
     *                     more, so the client's read of it stalls until the read timeout (a body cut mid-stream);
     *                     0 for a complete reply
     */
    record Reply(int status, String contentType, String body, String location, Duration delay,
            Map<String, String> headers, int missingBytes) {

        Reply(int status, String contentType, String body, String location) {
            this(status, contentType, body, location, null, Map.of(), 0);
        }

        Reply after(Duration pause) {
            return new Reply(status, contentType, body, location, pause, headers, missingBytes);
        }

        Reply withHeader(String name, String value) {
            return new Reply(status, contentType, body, location, delay, Map.of(name, value), missingBytes);
        }

        Reply truncatedBy(int missing) {
            return new Reply(status, contentType, body, location, delay, headers, missing);
        }
    }

    private static final int OK = 200;
    private static final String JSON = "application/json";

    private final List<CapturedRequest> requests = new CopyOnWriteArrayList<>();
    private final AtomicReference<Reply> reply = new AtomicReference<>();
    /** One-shot replies served first, in order, before falling back to {@link #reply} (US-7343 T06). */
    private final Queue<Reply> sequence = new ConcurrentLinkedQueue<>();
    private final AtomicReference<Duration> delay = new AtomicReference<>();
    private final AtomicReference<java.util.function.Function<CapturedRequest, Reply>> dynamicReply = new AtomicReference<>();
    private HttpServer server;
    private ExecutorService executor;
    private boolean startedByTest;

    @Override
    public void beforeAll(ExtensionContext context) throws IOException {
        start();
    }

    @Override
    public void afterAll(ExtensionContext context) {
        stop();
    }

    @Override
    public void beforeEach(ExtensionContext context) throws IOException {
        requests.clear();
        sequence.clear();
        reply.set(new Reply(OK, JSON, "{}", null));
        dynamicReply.set(null);
        delay.set(Duration.ZERO);
        if (server == null) {
            start();
            startedByTest = true;
        }
    }

    @Override
    public void afterEach(ExtensionContext context) {
        if (startedByTest) {
            stop();
        }
    }

    private void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        executor = Executors.newCachedThreadPool();
        server.setExecutor(executor);
        server.createContext("/", exchange -> {
            CapturedRequest captured = new CapturedRequest(exchange.getRequestMethod(), exchange.getRequestURI().getRawPath(),
                    exchange.getRequestURI().getRawQuery(), exchange.getRequestHeaders().getFirst("Authorization"),
                    exchange.getRequestHeaders().getFirst("Accept"));
            requests.add(captured);
            exchange.getRequestBody().readAllBytes();
            java.util.function.Function<CapturedRequest, Reply> handler = dynamicReply.get();
            Reply next = sequence.poll();
            Reply current = handler != null ? handler.apply(captured) : (next == null ? reply.get() : next);
            // The reply is chosen before the wait, so a slow first reply never delays the choice of the second.
            sleep(current.delay() != null ? current.delay() : delay.get());
            byte[] bytes = current.body().getBytes(StandardCharsets.UTF_8);
            if (current.contentType() != null) {
                exchange.getResponseHeaders().add("Content-Type", current.contentType());
            }
            current.headers().forEach(exchange.getResponseHeaders()::add);
            if (current.location() != null) {
                exchange.getResponseHeaders().add("Location", current.location());
            }
            try {
                long declared = bytes.length + current.missingBytes();
                exchange.sendResponseHeaders(current.status(), declared == 0 ? -1 : declared);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(bytes);
                }
            } catch (IOException ignored) {
                // the client gave up (timeout scenario)
            }
        });
        server.start();
    }

    private void stop() {
        server.stop(0);
        executor.shutdownNow();
        server = null;
        startedByTest = false;
    }

    /**
     * Sets the reply sent to every following request.
     *
     * @param status      HTTP status
     * @param contentType value of {@code Content-Type}, or {@code null} for none
     * @param body        response body
     */
    public void respond(int status, String contentType, String body) {
        respond(reply(status, contentType, body));
    }

    /**
     * Sets a complete reply, with its own delay and headers if it has them, for every following request.
     *
     * @param fixed the reply
     */
    void respond(Reply fixed) {
        dynamicReply.set(null);
        reply.set(fixed);
    }

    /**
     * Sets a dynamic reply function computed per captured request.
     *
     * @param bodyProvider function returning the response body for a captured request
     */
    public void respondWith(java.util.function.Function<CapturedRequest, String> bodyProvider) {
        dynamicReply.set(req -> new Reply(OK, JSON, bodyProvider.apply(req), null));
    }

    /**
     * Builds a reply with no {@code Location}, for {@link #respondInSequence(Reply...)}.
     *
     * @param status      HTTP status
     * @param contentType value of {@code Content-Type}, or {@code null} for none
     * @param body        response body
     * @return the reply
     */
    static Reply reply(int status, String contentType, String body) {
        return new Reply(status, contentType, body, null);
    }

    /**
     * Queues one-shot replies: the next requests get them in order, then the fake falls back to the reply set with
     * {@link #respond(int, String, String)} (US-7343 T06, to script a {@code 401} followed by a {@code 200}).
     *
     * @param replies the replies, in the order the requests will get them
     */
    void respondInSequence(Reply... replies) {
        sequence.addAll(List.of(replies));
    }

    /**
     * Sets a redirect with an empty body as the reply to every following request.
     *
     * @param status   a {@code 3xx} status
     * @param location value of {@code Location}
     */
    void redirect(int status, String location) {
        reply.set(new Reply(status, null, "", location));
    }

    /**
     * Makes the fake wait before replying to every following request; a reply's own delay overrides it.
     *
     * @param pause time to wait
     */
    void delay(Duration pause) {
        delay.set(pause);
    }

    /**
     * Base URL of the fake, with no trailing slash.
     *
     * @return the URL a client can use as its base
     */
    public String baseUrl() {
        return "http://localhost:" + server.getAddress().getPort();
    }

    /**
     * Requests received since the test started, in arrival order.
     *
     * @return a snapshot of the captured requests
     */
    List<CapturedRequest> requests() {
        return List.copyOf(requests);
    }

    /**
     * Number of requests received since the test started.
     *
     * @return the request count
     */
    public int requestCount() {
        return requests.size();
    }

    private static void sleep(Duration pause) {
        try {
            Thread.sleep(pause);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
