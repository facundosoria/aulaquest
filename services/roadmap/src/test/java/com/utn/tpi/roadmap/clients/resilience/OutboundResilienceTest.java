package com.utn.tpi.roadmap.clients.resilience;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.utn.tpi.roadmap.clients.ClientHttpTimeouts;
import com.utn.tpi.roadmap.clients.ClientMode;
import com.utn.tpi.roadmap.clients.courses.CourseParticipantsProperties;
import com.utn.tpi.roadmap.clients.courses.HttpCourseParticipantsClient;
import com.utn.tpi.roadmap.clients.courses.ParticipantsUnavailableException;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Breaker y reintento armados como en producción y contra un servidor HTTP real:
 * con un mock no se ve si el reintento vuelve a salir a la red ni si el circuito
 * abierto evita la llamada.
 */
class OutboundResilienceTest {

    /** Llamadas que evalúa el breaker antes de decidir. */
    private static final int WINDOW = 4;

    /** Espera con el circuito abierto. */
    private static final Duration OPEN_WAIT = Duration.ofMillis(200);

    /** Servidor local del escenario. */
    private HttpServer server;

    /** Pedidos que llegaron al servidor. */
    private final AtomicInteger hits = new AtomicInteger();

    /** Estados que devuelve el servidor, en orden; vacío significa 200. */
    private final Queue<Integer> statuses = new ConcurrentLinkedQueue<>();

    /** Registro de métricas del escenario. */
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();

    /** Protección bajo prueba. */
    private OutboundResilience resilience;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::answer);
        server.start();
        resilience = new OutboundResilience(new OutboundResilienceProperties(WINDOW, WINDOW, 50, OPEN_WAIT, 1,
                Duration.ofMillis(1)), meters);
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    private void answer(HttpExchange exchange) throws IOException {
        hits.incrementAndGet();
        exchange.getRequestBody().readAllBytes();
        Integer status = statuses.poll();
        exchange.sendResponseHeaders(status == null ? 200 : status, -1);
        exchange.close();
    }

    private RestClient client(OutboundDestination destination) {
        return resilience.protect(RestClient.builder()
                .baseUrl("http://127.0.0.1:" + server.getAddress().getPort())
                .requestFactory(ClientHttpTimeouts.requestFactory(Duration.ofSeconds(2))), destination).build();
    }

    private static void get(RestClient client) {
        client.get().uri("/test").retrieve().toBodilessEntity();
    }

    private void fail(RestClient client, int times, int status) {
        for (int i = 0; i < times; i++) {
            statuses.add(status);
            assertThatExceptionOfType(RestClientException.class).isThrownBy(() -> get(client));
        }
    }

    private void opened(RestClient client) {
        fail(client, WINDOW, 500);
        assertThat(resilience.breaker(OutboundDestination.COURSES).getState()).isEqualTo(CircuitBreaker.State.OPEN);
    }

    @Nested
    @DisplayName("circuit breaker")
    class Breaker {

        @Test
        @DisplayName("tras los fallos, la siguiente llamada no sale a la red")
        void openCircuitDoesNotReachTheServer() {
            RestClient client = client(OutboundDestination.COURSES);
            opened(client);
            int before = hits.get();

            assertThatExceptionOfType(RestClientException.class).isThrownBy(() -> get(client))
                    .withRootCauseInstanceOf(CircuitOpenException.class);

            assertThat(hits).hasValue(before);
        }

        @Test
        @DisplayName("un 404 no abre el circuito")
        void clientErrorsDoNotOpenTheCircuit() {
            RestClient client = client(OutboundDestination.COURSES);
            for (int i = 0; i < WINDOW * 2; i++) {
                statuses.add(404);
                assertThatExceptionOfType(HttpClientErrorException.NotFound.class).isThrownBy(() -> get(client));
            }

            assertThat(resilience.breaker(OutboundDestination.COURSES).getState())
                    .isEqualTo(CircuitBreaker.State.CLOSED);
        }

        @Test
        @DisplayName("se recupera después de la espera")
        void closesAgainAfterTheWait() throws InterruptedException {
            RestClient client = client(OutboundDestination.COURSES);
            opened(client);
            Thread.sleep(OPEN_WAIT.multipliedBy(2).toMillis());

            get(client);

            assertThat(resilience.breaker(OutboundDestination.COURSES).getState())
                    .isEqualTo(CircuitBreaker.State.CLOSED);
        }

        @Test
        @DisplayName("un destino caído no corta a los demás")
        void destinationsAreIndependent() {
            opened(client(OutboundDestination.COURSES));

            get(client(OutboundDestination.ACCOUNTING));

            assertThat(resilience.breaker(OutboundDestination.ACCOUNTING).getState())
                    .isEqualTo(CircuitBreaker.State.CLOSED);
        }

        @Test
        @DisplayName("con el circuito abierto el cliente informa indisponibilidad, no una lista vacía")
        void clientsMapTheOpenCircuitToUnavailable() {
            opened(client(OutboundDestination.COURSES));
            RestClient.Builder builder = resilience.protect(RestClient.builder()
                    .requestFactory(ClientHttpTimeouts.requestFactory(Duration.ofSeconds(2))),
                    OutboundDestination.COURSES);
            HttpCourseParticipantsClient participants = new HttpCourseParticipantsClient(builder,
                    new CourseParticipantsProperties("http://127.0.0.1:" + server.getAddress().getPort(),
                            "/participants/{courseCohortId}", 10, 10, Duration.ofSeconds(2),
                            Duration.ofSeconds(8), Duration.ofSeconds(30), "course", "scope", ClientMode.HTTP),
                    target -> "token");

            assertThatExceptionOfType(ParticipantsUnavailableException.class).isThrownBy(() ->
                    OrganizationContext.withOrganization(UUID.randomUUID(),
                            () -> participants.validatedStudentIds(UUID.randomUUID())));
        }

        @Test
        @DisplayName("expone el estado de cada breaker en las métricas")
        void publishesMetrics() {
            assertThat(meters.find("resilience4j.circuitbreaker.state").tag("name", "courses").gauges()).isNotEmpty();
        }
    }

    @Nested
    @DisplayName("armado de los clientes")
    class Wiring {

        @Test
        @DisplayName("client no modifica el builder compartido")
        void clientDoesNotChangeTheSharedBuilder() {
            RestClient.Builder shared = RestClient.builder()
                    .baseUrl("http://127.0.0.1:" + server.getAddress().getPort());

            resilience.client(shared, Duration.ofSeconds(2), OutboundDestination.COURSES);
            statuses.addAll(List.of(500, 500, 500, 500));
            for (int i = 0; i < WINDOW; i++) {
                assertThatExceptionOfType(RestClientException.class).isThrownBy(() -> get(shared.build()));
            }

            assertThat(resilience.breaker(OutboundDestination.COURSES).getMetrics().getNumberOfFailedCalls()).isZero();
        }

        @Test
        @DisplayName("ningún cliente arma su fábrica HTTP por fuera de la protección")
        void everyClientIsProtected() throws IOException {
            Path root = Path.of("src/main/java");
            try (Stream<Path> sources = Files.walk(root)) {
                assertThat(sources.filter(path -> path.toString().endsWith(".java"))
                        .filter(path -> !path.endsWith("OutboundResilience.java"))
                        .filter(OutboundResilienceTest::buildsItsOwnFactory))
                        .isEmpty();
            }
        }
    }

    private static boolean buildsItsOwnFactory(Path source) {
        try {
            return Files.readString(source).contains("ClientHttpTimeouts.requestFactory(");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Nested
    @DisplayName("reintento")
    class Retry {

        @Test
        @DisplayName("un GET con 503 se reintenta una vez y vuelve a salir a la red")
        void getIsRetriedOnServiceUnavailable() {
            statuses.add(503);

            get(client(OutboundDestination.COURSES));

            assertThat(hits).hasValue(2);
        }

        @Test
        @DisplayName("reintenta una sola vez")
        void retriesOnlyOnce() {
            statuses.addAll(List.of(503, 503, 503));

            assertThatExceptionOfType(HttpServerErrorException.ServiceUnavailable.class)
                    .isThrownBy(() -> get(client(OutboundDestination.COURSES)));

            assertThat(hits).hasValue(2);
        }

        @Test
        @DisplayName("un 500 no se reintenta")
        void otherServerErrorsAreNotRetried() {
            statuses.add(500);

            assertThatExceptionOfType(HttpServerErrorException.class)
                    .isThrownBy(() -> get(client(OutboundDestination.COURSES)));

            assertThat(hits).hasValue(1);
        }

        @Test
        @DisplayName("un POST nunca se reintenta")
        void postIsNeverRetried() {
            statuses.add(503);

            assertThatExceptionOfType(HttpServerErrorException.ServiceUnavailable.class).isThrownBy(() ->
                    client(OutboundDestination.AUTH).post().uri("/test").body("x").retrieve().toBodilessEntity());

            assertThat(hits).hasValue(1);
        }

        @Test
        @DisplayName("un reintento exitoso no cuenta como fallo del breaker")
        void aSuccessfulRetryIsNotAFailure() {
            statuses.add(503);

            get(client(OutboundDestination.COURSES));

            assertThat(resilience.breaker(OutboundDestination.COURSES).getMetrics().getNumberOfFailedCalls()).isZero();
        }

        @Test
        @DisplayName("una conexión rechazada termina en error de cliente y cuenta como fallo")
        void refusedConnectionFails() throws IOException {
            int closedPort;
            try (ServerSocket socket = new ServerSocket(0)) {
                closedPort = socket.getLocalPort();
            }
            RestClient client = resilience.protect(RestClient.builder()
                    .baseUrl("http://127.0.0.1:" + closedPort)
                    .requestFactory(ClientHttpTimeouts.requestFactory(Duration.ofSeconds(2))),
                    OutboundDestination.MOTOR).build();

            assertThatExceptionOfType(RestClientException.class).isThrownBy(() -> get(client));

            assertThat(resilience.breaker(OutboundDestination.MOTOR).getMetrics().getNumberOfFailedCalls()).isEqualTo(1);
        }
    }
}
