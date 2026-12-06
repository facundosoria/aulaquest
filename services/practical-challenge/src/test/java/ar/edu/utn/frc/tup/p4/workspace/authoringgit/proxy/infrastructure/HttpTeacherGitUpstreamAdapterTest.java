package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.infrastructure;

import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.application.TeacherGitUpstreamRequest;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.application.TeacherGitUpstreamResponse;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Streaming and server-side credential behaviour of the teacher upstream adapter. */
class HttpTeacherGitUpstreamAdapterTest {

    private static final String AUTHORIZATION = "Basic c2VjcmV0";

    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    private HttpTeacherGitUpstreamAdapter adapter() {
        return new HttpTeacherGitUpstreamAdapter(new TeacherGitProperties("http://127.0.0.1", 1024 * 1024,
                65536, 256, 1024 * 1024, Duration.ofSeconds(2), Duration.ofSeconds(10), "/tmp/teacher-git"));
    }

    private String start(com.sun.net.httpserver.HttpHandler handler) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", handler);
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/org/repo.git";
    }

    @Test
    void streamsTheStagedBodyAndAddsTheServerCredential() throws IOException {
        byte[] body = "0000PACK".getBytes(StandardCharsets.US_ASCII);
        AtomicReference<String> auth = new AtomicReference<>();
        AtomicReference<byte[]> received = new AtomicReference<>();
        String base = start(exchange -> {
            auth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            received.set(exchange.getRequestBody().readAllBytes());
            send(exchange, 200, "result".getBytes(StandardCharsets.UTF_8));
        });

        TeacherGitUpstreamResponse response = adapter().exchange(new TeacherGitUpstreamRequest("POST",
                base + "/git-receive-pack", Map.of("Content-Type", "application/x-git-receive-pack-request"),
                new ByteArrayInputStream(body), body.length, AUTHORIZATION));

        assertThat(response.status()).isEqualTo(200);
        assertThat(auth.get()).isEqualTo(AUTHORIZATION);
        assertThat(received.get()).isEqualTo(body);
        assertThat(response.body().readAllBytes()).isEqualTo("result".getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void doesNotFollowRedirects() throws IOException {
        String base = start(exchange -> {
            exchange.getResponseHeaders().add("Location", "http://example.invalid/");
            send(exchange, 302, new byte[0]);
        });

        TeacherGitUpstreamResponse response = adapter().exchange(new TeacherGitUpstreamRequest("GET",
                base + "/info/refs?service=git-upload-pack", Map.of(), null, -1, AUTHORIZATION));

        assertThat(response.status()).isEqualTo(302);
        response.body().close();
    }

    @Test
    void enforcesTheConfiguredRequestTimeoutOnSlowHeaders() throws IOException {
        String base = start(exchange -> {
            try {
                Thread.sleep(500);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            send(exchange, 200, new byte[0]);
        });
        HttpTeacherGitUpstreamAdapter fast = new HttpTeacherGitUpstreamAdapter(new TeacherGitProperties(
                "http://127.0.0.1", 1024, 1024, 10, 1024, Duration.ofMillis(50), Duration.ofMillis(100),
                "/tmp/teacher-git"));

        assertThatThrownBy(() -> fast.exchange(new TeacherGitUpstreamRequest("GET",
                base + "/info/refs?service=git-upload-pack", Map.of(), null, -1, AUTHORIZATION)))
                .isInstanceOf(TeacherGitUpstreamException.class);
    }

    @Test
    void masksTheUrlAndCredentialInTheTextForm() {
        TeacherGitUpstreamRequest request = new TeacherGitUpstreamRequest("POST",
                "https://github.com/org/repo.git/git-receive-pack", Map.of(), null, -1, AUTHORIZATION);

        assertThat(request.toString()).doesNotContain("github.com", AUTHORIZATION);
    }

    @Test
    void reportsAnUnreachableProviderWithoutLeakingTheUrl() {
        TeacherGitUpstreamRequest request = new TeacherGitUpstreamRequest("GET",
                "http://127.0.0.1:1/org/repo.git/info/refs", Map.of(), null, -1, AUTHORIZATION);

        assertThatThrownBy(() -> adapter().exchange(request))
                .isInstanceOf(TeacherGitUpstreamException.class)
                .hasMessageNotContaining("127.0.0.1");
    }

    private static void send(HttpExchange exchange, int status, byte[] body) throws IOException {
        exchange.sendResponseHeaders(status, body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }
}
