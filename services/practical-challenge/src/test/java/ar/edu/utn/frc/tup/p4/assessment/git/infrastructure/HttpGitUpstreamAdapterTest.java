package ar.edu.utn.frc.tup.p4.assessment.git.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitProxyException;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitProxyFailure;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitUpstreamRequest;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitUpstreamResponse;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Streaming against a local mock upstream, no real GitHub (GIT-001, GIT-003, GIT-016). */
class HttpGitUpstreamAdapterTest {

    private static final String SECRET = "Basic c2VjcmV0LXRva2Vu";

    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    private HttpGitUpstreamAdapter adapter(long maxPackBytes, int observationBytes) {
        return new HttpGitUpstreamAdapter(new AssessmentGitProperties("http://127.0.0.1", Duration.ofSeconds(60),
                maxPackBytes, observationBytes, Duration.ofSeconds(2), Duration.ofSeconds(10)));
    }

    private String start(HttpHandler handler) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", handler);
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/owner/repo.git";
    }

    private GitUpstreamRequest get(String url) {
        return new GitUpstreamRequest("GET", url + "/info/refs?service=git-upload-pack", Map.of("Accept", "*/*"),
                null, -1, SECRET);
    }

    @Test
    void streamsALargeResponseWithoutBufferingItWhole() throws IOException {
        byte[] large = new byte[3_000_000];
        for (int index = 0; index < large.length; index++) {
            large[index] = (byte) (index % 251);
        }
        AtomicReference<String> auth = new AtomicReference<>();
        String base = start(exchange -> {
            auth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            exchange.getResponseHeaders().add("Content-Type", "application/x-git-upload-pack-advertisement");
            send(exchange, 200, large);
        });

        GitUpstreamResponse response = adapter(1024, 64).exchange(get(base));

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.contentType()).isEqualTo("application/x-git-upload-pack-advertisement");
        try (InputStream body = response.body()) {
            assertThat(body.readNBytes(3_000_000)).isEqualTo(large);
        }
        assertThat(auth.get()).isEqualTo(SECRET);
        assertThat(response.requestPrefix()).isEmpty();
    }

    @Test
    void capturesTheBoundedPrefixOfAPushAndRelaysTheWholeBody() throws IOException {
        byte[] body = new byte[500];
        headBody(body);
        AtomicInteger received = new AtomicInteger(-1);
        String base = start(exchange -> {
            received.set(exchange.getRequestBody().readAllBytes().length);
            send(exchange, 200, "ok".getBytes(StandardCharsets.UTF_8));
        });
        GitUpstreamRequest request = new GitUpstreamRequest("POST", base + "/git-receive-pack",
                Map.of("Content-Type", "application/x-git-receive-pack-request"), new ByteArrayInputStream(body),
                body.length, SECRET);

        GitUpstreamResponse response = adapter(1024 * 1024, 64).exchange(request);

        assertThat(received.get()).isEqualTo(body.length);
        assertThat(response.requestPrefix()).isEqualTo(java.util.Arrays.copyOf(body, 64));
        response.body().close();
    }

    @Test
    void rejectsAChunkedBodyAboveTheLimit() {
        byte[] body = new byte[4096];
        String base;
        try {
            base = start(exchange -> {
                try {
                    exchange.getRequestBody().readAllBytes();
                } catch (IOException aborted) {
                    // The proxy aborts the upload once the limit is crossed.
                }
                send(exchange, 200, new byte[0]);
            });
        } catch (IOException failure) {
            throw new IllegalStateException(failure);
        }
        GitUpstreamRequest request = new GitUpstreamRequest("POST", base + "/git-receive-pack", Map.of(),
                new ByteArrayInputStream(body), -1, SECRET);

        assertThatThrownBy(() -> adapter(100, 64).exchange(request))
                .isInstanceOf(GitProxyException.class)
                .satisfies(error -> assertThat(((GitProxyException) error).failure())
                        .isEqualTo(GitProxyFailure.PACK_TOO_LARGE));
    }

    @Test
    void passesAnUpstreamErrorStatusWithoutTouchingTheBody() throws IOException {
        String base = start(exchange -> send(exchange, 403, "forbidden upstream url".getBytes(StandardCharsets.UTF_8)));

        GitUpstreamResponse response = adapter(1024, 64).exchange(get(base));

        assertThat(response.status()).isEqualTo(403);
        assertThat(response.body().readAllBytes()).isEqualTo("forbidden upstream url".getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void failsAsAnUpstreamErrorWhenTheProviderIsUnreachable() {
        HttpGitUpstreamAdapter failing = adapter(1024, 64);
        GitUpstreamRequest request = new GitUpstreamRequest("GET", "http://127.0.0.1:1/owner/repo.git/info/refs",
                Map.of(), null, -1, SECRET);

        assertThatThrownBy(() -> failing.exchange(request))
                .isInstanceOf(GitProxyException.class)
                .satisfies(error -> assertThat(((GitProxyException) error).failure())
                        .isEqualTo(GitProxyFailure.UPSTREAM_ERROR));
    }

    private static void headBody(byte[] body) {
        byte[] literal = "0000".getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(literal, 0, body, 0, literal.length);
    }

    private static void send(HttpExchange exchange, int status, byte[] body) throws IOException {
        exchange.sendResponseHeaders(status, body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }
}
