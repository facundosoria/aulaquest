package ar.edu.utn.frc.tup.p4.platform.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import ar.edu.utn.frc.tup.p4.platform.job.dto.JwksStatus;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

/** The JWKS probe records the published key ids and never holds the shared scheduler thread on a hung endpoint. */
class JwksRefreshJobTest {
    /** Probe deadline used in the test, far below the server hang. */
    private static final long TIMEOUT_MS = 300L;
    /** How long the stub endpoint holds a request it decides not to answer. */
    private static final long HANG_MS = 30_000L;
    /** Delay slower than the probe deadline but inside the default read timeout. */
    private static final long SLOW_MS = 1_200L;
    /** Generous upper bound proving the probe gave up instead of waiting for the hang. */
    private static final Duration GIVE_UP_BOUND = Duration.ofSeconds(10);
    private static final String JWKS = """
            {"keys":[{"kid":"key-b","kty":"RSA"},{"kid":"key-a","kty":"RSA"}]}
            """;

    private HttpServer server;
    private ExecutorService handlers;
    private final AtomicInteger requests = new AtomicInteger();
    private volatile boolean hang;
    private volatile long delayMs;

    @BeforeEach
    void startEndpoint() throws IOException {
        handlers = Executors.newCachedThreadPool();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(handlers);
        server.createContext("/.well-known/jwks.json", this::answer);
        server.start();
    }

    @AfterEach
    void stopEndpoint() {
        server.stop(0);
        handlers.shutdownNow();
    }

    @Test
    void refreshRecordsTheSortedKeyIdsOfTheEndpoint() {
        JwksRefreshJob job = job();

        job.refresh();

        JwksStatus status = job.status();
        assertThat(status.result()).isEqualTo("ok");
        assertThat(status.keyCount()).isEqualTo(2);
        assertThat(status.kids()).containsExactly("key-a", "key-b");
        assertThat(status.updatedAt()).isNotNull();
    }

    @Test
    void refreshGivesUpOnAHungEndpointAndKeepsTheLastKnownKeys() {
        JwksRefreshJob job = job();
        job.refresh();
        JwksStatus known = job.status();
        hang = true;

        Instant started = Instant.now();
        job.refresh();

        assertThat(Duration.between(started, Instant.now())).isLessThan(GIVE_UP_BOUND);
        JwksStatus status = job.status();
        assertThat(status.result()).startsWith("failed: ");
        assertThat(status.keyCount()).isEqualTo(2);
        assertThat(status.kids()).isEqualTo(List.of("key-a", "key-b"));
        assertThat(status.updatedAt()).isEqualTo(known.updatedAt());
        assertThat(requests.get()).isEqualTo(2);
    }

    @Test
    void aNonPositiveDeadlineIsRejectedNamingTheProperty() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new JwksRefreshJob(RestClient.builder(), "http://127.0.0.1/jwks", 0L))
                .withMessageContaining("app.jwks-timeout-ms");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new JwksRefreshJob(RestClient.builder(), "http://127.0.0.1/jwks", -1L))
                .withMessageContaining("app.jwks-timeout-ms");
    }

    @Test
    void theSharedBuilderKeepsItsOwnDeadlineAfterTheJobTakesIt() {
        RestClient.Builder shared = RestClient.builder();
        JwksRefreshJob job = new JwksRefreshJob(shared, url(), TIMEOUT_MS);
        job.refresh();

        // Slower than the probe deadline but well inside the default read timeout:
        // a client that inherits the probe factory fails, one that does not succeeds.
        delayMs = SLOW_MS;

        assertThat(shared.build().get().uri(url()).retrieve().body(String.class)).contains("kid");
    }

    private JwksRefreshJob job() {
        return new JwksRefreshJob(RestClient.builder(), url(), TIMEOUT_MS);
    }

    private String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/.well-known/jwks.json";
    }

    private void answer(HttpExchange exchange) throws IOException {
        try (exchange) {
            requests.incrementAndGet();
            if (hang) {
                // Accept the request and never answer within the probe deadline.
                Thread.sleep(HANG_MS);
                return;
            }
            if (delayMs > 0) {
                Thread.sleep(delayMs);
            }
            byte[] body = JWKS.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
