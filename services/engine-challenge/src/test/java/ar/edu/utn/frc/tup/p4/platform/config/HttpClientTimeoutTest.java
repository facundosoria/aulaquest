package ar.edu.utn.frc.tup.p4.platform.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import io.micrometer.observation.ObservationRegistry;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

/** Locks the gateway connect/read timeouts so a hung dependency cannot stall a request (G09-HU30). */
class HttpClientTimeoutTest {
    /** Client read timeout used in the test, far below the server hang. */
    private static final long READ_TIMEOUT_MS = 500L;
    /** Courses parameter read deadline is independent of the default Gateway client. */
    private static final long PARAMETERS_READ_TIMEOUT_MS = 2500L;
    /** How long the stub server holds the connection without responding. */
    private static final long SERVER_HANG_SECONDS = 60L;
    /** Generous upper bound proving the client gave up instead of hanging. */
    private static final Duration GIVE_UP_BOUND = Duration.ofSeconds(15);

    @Test
    void gatewayClientGivesUpOnAHangingDependency() throws Exception {
        try (ServerSocket hanging = new ServerSocket(0);
                ExecutorService server = Executors.newSingleThreadExecutor()) {
            server.submit(() -> holdConnection(hanging));
            RestClient client = new HttpClientConfig().gatewayRestClient(
                    RestClient.builder(), "http://127.0.0.1:" + hanging.getLocalPort(),
                    1000L, READ_TIMEOUT_MS, ObservationRegistry.NOOP);

            Instant started = Instant.now();
            assertThatThrownBy(() -> client.get().uri("/hang").retrieve().toBodilessEntity())
                    .isInstanceOf(ResourceAccessException.class)
                    .hasStackTraceContaining("timed out");
            assertThat(Duration.between(started, Instant.now())).isLessThan(GIVE_UP_BOUND);
            server.shutdownNow();
            server.awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    @Test
    void parameterClientAllowsSlowerResponsesWithoutChangingDefaultDeadline() throws Exception {
        HttpServer delayed = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        try (ExecutorService server = Executors.newCachedThreadPool()) {
            delayed.setExecutor(server);
            delayed.createContext("/parameters", exchange -> {
                try (exchange) {
                    // Simulate a response slower than the default client's read deadline.
                    Thread.sleep(READ_TIMEOUT_MS * 2);
                    exchange.sendResponseHeaders(200, 0);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            });
            delayed.start();
            HttpClientConfig configuration = new HttpClientConfig();
            RestClient gateway = configuration.gatewayRestClient(
                    RestClient.builder(), "http://127.0.0.1:" + delayed.getAddress().getPort(),
                    1000L, READ_TIMEOUT_MS, ObservationRegistry.NOOP);
            RestClient parameters = configuration.courseParametersRestClient(gateway, 1000L, PARAMETERS_READ_TIMEOUT_MS);

            assertThat(parameters.get().uri("/parameters").retrieve().toBodilessEntity()
                    .getStatusCode().value()).isEqualTo(200);
            assertThatThrownBy(() -> gateway.get().uri("/parameters").retrieve().toBodilessEntity())
                    .isInstanceOf(ResourceAccessException.class)
                    .hasStackTraceContaining("timed out");
        } finally {
            delayed.stop(0);
        }
    }

    private void holdConnection(ServerSocket hanging) {
        try (Socket accepted = hanging.accept()) {
            Thread.sleep(Duration.ofSeconds(SERVER_HANG_SECONDS).toMillis());
        } catch (IOException | InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
