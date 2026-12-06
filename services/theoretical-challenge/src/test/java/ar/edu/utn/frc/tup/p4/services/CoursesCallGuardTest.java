package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.configs.CoursesCircuitBreakerProperties;
import ar.edu.utn.frc.tup.p4.configs.CoursesClientConfig;
import ar.edu.utn.frc.tup.p4.configs.CoursesClientProperties;
import ar.edu.utn.frc.tup.p4.configs.ServiceTokenProperties;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.exceptions.CoursesFailureReason;
import ar.edu.utn.frc.tup.p4.exceptions.CoursesUnavailableException;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/**
 * HU23-CA2 y escenario 2: que pasa cuando el Tema 02 no responde a tiempo, no se puede conectar o
 * responde con un error propio.
 *
 * <p>El "Tema 02" es un servidor HTTP del JDK levantado por el test, con rutas propias del test: no
 * representa ningun endpoint real de Cursos. Hace falta un servidor de verdad porque un timeout de
 * lectura solo se puede probar con el cliente real; un mock del {@code RestClient} no espera nada.</p>
 */
class CoursesCallGuardTest {

    /** Tiempo limite de lectura de los tests: corto para que el escenario 2 no demore la suite. */
    private static final Duration READ_TIMEOUT = Duration.ofMillis(300);

    /** Margen para considerar que la operacion "termino en el tiempo esperado". */
    private static final Duration MARGIN = Duration.ofMillis(700);

    /** Cuanto se le pide esperar a quien nos llamo. */
    private static final Duration RETRY_AFTER = Duration.ofSeconds(30);

    /** Un id de usuario inventado, que viaja en la URL y no tiene que aparecer en el log. */
    private static final String PRIVATE_ID = "alumno-secreto-42";

    /** Retiene la respuesta lenta hasta que termina el test. */
    private final CountDownLatch release = new CountDownLatch(1);

    /** Las conexiones que abre cada test, para cerrarlas al terminar. */
    private final List<HttpClient> httpClients = new ArrayList<>();

    private HttpServer server;
    private ExecutorService executor;
    private RestClient client;
    private CoursesCallGuard guard;

    /** Donde cuenta las fallas el guardian del test. */
    private final MeterRegistry registry = new SimpleMeterRegistry();

    @BeforeEach
    void startFakeCourses() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        executor = Executors.newCachedThreadPool();
        server.setExecutor(executor);
        server.createContext("/ok", exchange -> respond(exchange, HttpStatus.OK, "{\"answer\":\"yes\"}"));
        server.createContext("/slow", exchange -> {
            awaitRelease();
            respond(exchange, HttpStatus.OK, "{}");
        });
        server.createContext("/unavailable", exchange -> respond(exchange, HttpStatus.SERVICE_UNAVAILABLE, ""));
        server.createContext("/broken", exchange -> respond(exchange, HttpStatus.INTERNAL_SERVER_ERROR, ""));
        server.createContext("/forbidden", exchange -> respond(exchange, HttpStatus.FORBIDDEN, ""));
        server.createContext("/missing", exchange -> respond(exchange, HttpStatus.NOT_FOUND, ""));
        server.createContext("/garbage", exchange -> respond(exchange, HttpStatus.OK, "{esto no es json"));
        server.createContext("/html", exchange -> {
            final byte[] page = "<html><body>error</body></html>".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set(HttpHeaders.CONTENT_TYPE, "text/html");
            exchange.sendResponseHeaders(HttpStatus.OK.value(), page.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(page);
            }
        });
        server.createContext("/cut", exchange -> {
            // Anuncia 100 bytes, manda 10 y corta: la conexion se cae mientras llega el cuerpo.
            exchange.getResponseHeaders().set(HttpHeaders.CONTENT_TYPE, "application/json");
            exchange.sendResponseHeaders(HttpStatus.OK.value(), 100);
            final OutputStream out = exchange.getResponseBody();
            out.write("{\"answer\":".getBytes(StandardCharsets.UTF_8));
            out.flush();
            exchange.close();
        });
        server.start();

        final URI gateway = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
        client = clientFor(gateway);
        guard = guardFor(gateway);
    }

    @AfterEach
    void stopFakeCourses() {
        release.countDown();
        server.stop(0);
        executor.shutdownNow();
        httpClients.forEach(HttpClient::close);
    }

    @Test
    @DisplayName("HU23-CA2 escenario 2: si Cursos no responde a tiempo, la operacion termina en el tiempo limite con 503")
    void slowCoursesEndsWithinTheTimeoutAsUnavailable() {
        final long start = System.nanoTime();

        final CoursesUnavailableException ex = assertThrows(CoursesUnavailableException.class,
                () -> guard.call(() -> get("/slow")));

        final Duration elapsed = Duration.ofNanos(System.nanoTime() - start);
        assertTrue(elapsed.compareTo(READ_TIMEOUT.plus(MARGIN)) < 0,
                "tardo " + elapsed.toMillis() + " ms: tenia que cortar cerca de los " + READ_TIMEOUT.toMillis() + " ms");
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, ex.getStatusCode());
        assertEquals("30", ex.getHeaders().getFirst(HttpHeaders.RETRY_AFTER));
        assertEquals(CoursesUnavailableException.MESSAGE, ex.getReason());
    }

    @Test
    @DisplayName("HU23-CA2: si no se puede conectar con Cursos, 503 sin esperar el tiempo de lectura")
    void unreachableCoursesIsUnavailable() throws IOException {
        final CoursesCallGuard closedGuard;
        final RestClient closedClient;
        try (ServerSocket socket = new ServerSocket(0)) {
            final URI nobodyListening = URI.create("http://127.0.0.1:" + socket.getLocalPort());
            closedClient = clientFor(nobodyListening);
            closedGuard = guardFor(nobodyListening);
        }

        final CoursesUnavailableException ex = assertThrows(CoursesUnavailableException.class,
                () -> closedGuard.call(() -> closedClient.get().uri("/ok").retrieve().body(String.class)));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, ex.getStatusCode());
    }

    @Test
    @DisplayName("HU23-CA2: un 503 del gateway (Cursos caido) es 503 para quien nos llamo")
    void gatewayUnavailableIsUnavailable() {
        final CoursesUnavailableException ex = assertThrows(CoursesUnavailableException.class,
                () -> guard.call(() -> get("/unavailable")));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, ex.getStatusCode());
    }

    @Test
    @DisplayName("HU23-CA2: un 500 de Cursos no se propaga como 500 nuestro: es 503")
    void coursesInternalErrorIsUnavailable() {
        final CoursesUnavailableException ex = assertThrows(CoursesUnavailableException.class,
                () -> guard.call(() -> get("/broken")));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, ex.getStatusCode());
    }

    @Test
    @DisplayName("HU23-CA2: un 404 no se traduce: lo interpreta el puerto que haga la consulta")
    void clientErrorIsLeftForThePortToInterpret() {
        final HttpClientErrorException ex = assertThrows(HttpClientErrorException.class,
                () -> guard.call(() -> get("/missing")));

        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
    }

    @Test
    @DisplayName("HU23-CA2: un 403 es nuestro token mal configurado: 503 por rejected, nunca 500 ni un si")
    void forbiddenIsUnavailableAsRejected() {
        final CoursesUnavailableException ex = assertThrows(CoursesUnavailableException.class,
                () -> guard.call(() -> get("/forbidden")));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, ex.getStatusCode());
        assertEquals("30", ex.getHeaders().getFirst(HttpHeaders.RETRY_AFTER));
        assertEquals(1.0, failures(CoursesFailureReason.REJECTED));
    }

    @Test
    @DisplayName("HU23: si Cursos responde a tiempo, el guardian devuelve la respuesta sin tocarla")
    void timelyAnswerPassesThrough() {
        final String answer = "{\"answer\":\"yes\"}";

        assertEquals(answer, guard.call(() -> get("/ok")));
    }

    @Test
    @DisplayName("HU23-CA2: la falla original queda como causa, para el log")
    void originalFailureIsKeptAsCause() {
        final CoursesUnavailableException ex = assertThrows(CoursesUnavailableException.class,
                () -> guard.call(() -> get("/broken")));

        final HttpServerErrorException cause = assertInstanceOf(HttpServerErrorException.class, ex.getCause());
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, cause.getStatusCode());
    }

    @Test
    @DisplayName("HU23-CA2: un 200 con JSON roto no confirma nada: es 503 por invalid_response")
    void brokenJsonIsUnavailable() {
        final CoursesUnavailableException ex = assertThrows(CoursesUnavailableException.class,
                () -> guard.call(() -> read("/garbage")));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, ex.getStatusCode());
        assertEquals("30", ex.getHeaders().getFirst(HttpHeaders.RETRY_AFTER));
        assertEquals(1.0, failures(CoursesFailureReason.INVALID_RESPONSE));
    }

    @Test
    @DisplayName("HU23-CA2: un 200 con una pagina HTML en lugar de JSON es 503 por invalid_response")
    void htmlInsteadOfJsonIsUnavailable() {
        final CoursesUnavailableException ex = assertThrows(CoursesUnavailableException.class,
                () -> guard.call(() -> read("/html")));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, ex.getStatusCode());
        assertEquals(1.0, failures(CoursesFailureReason.INVALID_RESPONSE));
    }

    @Test
    @DisplayName("HU23-CA2: si la conexion se corta mientras llega el cuerpo, es 503 por connection, no un 500 nuestro")
    void connectionCutWhileReadingIsUnavailable() {
        final CoursesUnavailableException ex = assertThrows(CoursesUnavailableException.class,
                () -> guard.call(() -> read("/cut")));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, ex.getStatusCode());
        assertEquals(1.0, failures(CoursesFailureReason.CONNECTION));
        assertEquals(0.0, failures(CoursesFailureReason.INVALID_RESPONSE));
    }

    @Test
    @DisplayName("HU23-CA2: el log de una falla no escribe la URL, que lleva ids de usuarios")
    void failureLogNeverContainsTheUrl() {
        final Logger logger = (Logger) LoggerFactory.getLogger(CoursesCallGuard.class);
        final ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            assertThrows(CoursesUnavailableException.class, () -> guard.call(() -> get("/slow/" + PRIVATE_ID)));
            assertThrows(CoursesUnavailableException.class, () -> guard.call(() -> get("/broken/" + PRIVATE_ID)));
        } finally {
            logger.detachAppender(appender);
        }

        assertEquals(2, appender.list.size(), "cada falla deja una linea de log");
        for (final ILoggingEvent event : appender.list) {
            assertFalse(event.getFormattedMessage().contains(PRIVATE_ID), event.getFormattedMessage());
            assertFalse(event.getFormattedMessage().contains("127.0.0.1"), event.getFormattedMessage());
            assertNull(event.getThrowableProxy(), "la excepcion lleva la URL en su mensaje: no se loguea");
        }
    }

    /** Una respuesta JSON con forma: obliga al cliente a leer el cuerpo, como hara el puerto con su DTO. */
    record Probe(String answer) {
    }

    private Probe read(final String path) {
        return client.get().uri(path).retrieve().body(Probe.class);
    }

    private String get(final String path) {
        return client.get().uri(path).retrieve().body(String.class);
    }

    private RestClient clientFor(final URI gateway) {
        final CoursesClientConfig config = new CoursesClientConfig();
        final HttpClient httpClient = config.coursesHttpClient(properties(gateway));
        httpClients.add(httpClient);
        return config.coursesRestClient(RestClient.builder(), httpClient, properties(gateway), tokenProperties(gateway));
    }

    /** Un guardian con el breaker de produccion (20 llamadas): estos tests no llegan a abrirlo. */
    private CoursesCallGuard guardFor(final URI gateway) {
        final CircuitBreaker breaker = new CoursesClientConfig().coursesCircuitBreaker(properties(gateway),
                new CoursesCircuitBreakerProperties(50, 20), registry);
        return new CoursesCallGuard(properties(gateway), breaker, mock(ServiceTokenProvider.class), registry);
    }

    /** Cuantas fallas conto el guardian con ese motivo. */
    private double failures(final CoursesFailureReason reason) {
        return registry.get(CoursesCallGuard.FAILURES_METRIC)
                .tag(CoursesCallGuard.REASON_TAG, reason.tag())
                .counter()
                .count();
    }

    private static CoursesClientProperties properties(final URI gateway) {
        return new CoursesClientProperties(gateway, Duration.ofMillis(200), READ_TIMEOUT, RETRY_AFTER);
    }

    private static ServiceTokenProperties tokenProperties(final URI gateway) {
        return new ServiceTokenProperties(gateway, "theoretical-challenge-service", "", Duration.ofMillis(200),
                Duration.ofMillis(300), Duration.ofSeconds(30));
    }

    /**
     * Retiene la respuesta lenta hasta que termina el test. Sin tiempo limite a proposito: el
     * {@code @AfterEach} siempre la libera, y si no, {@code shutdownNow} interrumpe el hilo.
     */
    private void awaitRelease() {
        try {
            release.await();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private static void respond(final HttpExchange exchange, final HttpStatus status, final String body)
            throws IOException {
        final byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set(HttpHeaders.CONTENT_TYPE, "application/json");
        exchange.sendResponseHeaders(status.value(), bytes.length == 0 ? -1 : bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }
}
