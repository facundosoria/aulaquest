package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.configs.ServiceTokenClientConfig;
import ar.edu.utn.frc.tup.p4.configs.ServiceTokenProperties;
import ar.edu.utn.frc.tup.p4.dtos.tokens.ServiceTokenRequest;
import ar.edu.utn.frc.tup.p4.exceptions.ServiceTokenException;
import ar.edu.utn.frc.tup.p4.models.ServiceTokenGrant;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * HU23 (#4809): el servicio pide su propio token {@code client_credentials} y lo guarda hasta que vence,
 * como dice el contrato {@code micro-to-micro-calls-with-a-service-token} vigente.
 *
 * <p>El "gateway" es un servidor HTTP del JDK levantado por el test, con el path real del endpoint del
 * token. Hace falta un servidor de verdad para probar el cuerpo que viaja, los headers y el tiempo
 * limite de lectura con el cliente real.</p>
 */
class ServiceTokenClientTest {

    /** El id del cliente de servicio, el mismo que el del servicio. */
    private static final String CLIENT_ID = "theoretical-challenge-service";

    /** Un secreto inventado, que no tiene que aparecer en ningun log. */
    private static final String SECRET = "secreto-de-prueba-123";

    /** Cuanto dura cada token que emite el endpoint del test, como users-service por defecto. */
    private static final long EXPIRES_IN = 300;

    /** Cuanto antes de que venza se deja de usar un token. */
    private static final Duration REFRESH_MARGIN = Duration.ofSeconds(30);

    /**
     * Tiempo limite de lectura de los tests: corto para que el caso lento no demore la suite, pero con margen
     * para el primer pedido de la clase, que paga el arranque en frio de la JVM.
     */
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(1);

    /** Lo que se pide para consultar la pertenencia a una cohorte. */
    private static final ServiceTokenGrant COURSES = new ServiceTokenGrant("course-service", "course.enrollment.read");

    private final ObjectMapper json = JsonMapper.builder().build();

    /** Cuantos pedidos de token recibio el endpoint. */
    private final AtomicInteger requests = new AtomicInteger();

    /** El cuerpo y el header {@code Authorization} del ultimo pedido. */
    private final AtomicReference<String> lastBody = new AtomicReference<>();
    private final AtomicReference<String> lastAuthorization = new AtomicReference<>();

    /** Lo que responde el endpoint; por defecto, un token nuevo en cada pedido. */
    private final AtomicReference<Responder> responder = new AtomicReference<>(ServiceTokenClientTest::issue);

    /** Retiene la respuesta lenta hasta que termina el test. */
    private final CountDownLatch release = new CountDownLatch(1);

    private final List<HttpClient> httpClients = new ArrayList<>();
    private final MovableClock clock = new MovableClock(Instant.parse("2026-10-09T12:00:00Z"));

    private HttpServer server;
    private ExecutorService executor;
    private URI gateway;

    /** Una respuesta del endpoint del token, armada por cada test. */
    @FunctionalInterface
    interface Responder {
        void respond(HttpExchange exchange, int number) throws IOException;
    }

    @BeforeEach
    void startFakeGateway() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        executor = Executors.newCachedThreadPool();
        server.setExecutor(executor);
        server.createContext(ServiceTokenClient.TOKEN_PATH, exchange -> {
            final int number = requests.incrementAndGet();
            lastBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            lastAuthorization.set(exchange.getRequestHeaders().getFirst(HttpHeaders.AUTHORIZATION));
            responder.get().respond(exchange, number);
        });
        server.start();
        gateway = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
    }

    @AfterEach
    void stopFakeGateway() {
        release.countDown();
        server.stop(0);
        executor.shutdownNow();
        httpClients.forEach(HttpClient::close);
    }

    @Test
    @DisplayName("HU23 #4809: pide el token con client_credentials, la audiencia del destino y el cuerpo en snake_case")
    void requestsTheTokenWithClientCredentials() {
        final String token = client(SECRET).token(COURSES);

        assertEquals("token-1", token);
        final JsonNode body = json.readTree(lastBody.get());
        assertEquals(CLIENT_ID, body.get("client_id").asString());
        assertEquals(SECRET, body.get("client_secret").asString());
        assertEquals("client_credentials", body.get("grant_type").asString());
        assertEquals("course.enrollment.read", body.get("scope").asString());
        assertEquals("course-service", body.get("audience").asString());
        assertEquals(5, body.size(), "solo los cinco campos del contrato: " + body);
    }

    @Test
    @DisplayName("HU23 #4809: el pedido del token no lleva Authorization: el endpoint es publico")
    void tokenRequestCarriesNoAuthorization() {
        client(SECRET).token(COURSES);

        assertNull(lastAuthorization.get());
    }

    @Test
    @DisplayName("HU23 #4809: el token se guarda y se reusa mientras vale, sin volver a pedirlo")
    void tokenIsCachedWhileValid() {
        final ServiceTokenClient client = client(SECRET);

        final String first = client.token(COURSES);
        clock.advance(Duration.ofSeconds(EXPIRES_IN).minus(REFRESH_MARGIN).minusSeconds(1));
        final String second = client.token(COURSES);

        assertEquals(first, second);
        assertEquals(1, requests.get());
    }

    @Test
    @DisplayName("HU23 #4809: cuando falta menos que el margen para que venza, se pide uno nuevo")
    void tokenIsRenewedBeforeItExpires() {
        final ServiceTokenClient client = client(SECRET);

        final String first = client.token(COURSES);
        clock.advance(Duration.ofSeconds(EXPIRES_IN).minus(REFRESH_MARGIN));
        final String second = client.token(COURSES);

        assertNotEquals(first, second);
        assertEquals(2, requests.get());
    }

    @Test
    @DisplayName("HU23 #4809: un token por destino y operacion: otra audiencia pide otro token")
    void oneTokenPerAudienceAndScope() {
        final ServiceTokenClient client = client(SECRET);

        final String courses = client.token(COURSES);
        final String users = client.token(new ServiceTokenGrant("users-service", "users.profile.read"));

        assertNotEquals(courses, users);
        assertEquals(2, requests.get());
        assertEquals(courses, client.token(COURSES), "cada destino conserva el suyo");
    }

    @Test
    @DisplayName("HU23 #4809: si el destino rechaza el token, se descarta y el proximo es nuevo")
    void invalidatedTokenIsRequestedAgain() {
        final ServiceTokenClient client = client(SECRET);
        final String rejected = client.token(COURSES);

        client.invalidate(COURSES, rejected);

        assertNotEquals(rejected, client.token(COURSES));
        assertEquals(2, requests.get());
    }

    @Test
    @DisplayName("HU23 #4809: descartar un token que ya fue reemplazado no borra el nuevo")
    void invalidatingAnOldTokenKeepsTheNewOne() {
        final ServiceTokenClient client = client(SECRET);
        final String old = client.token(COURSES);
        client.invalidate(COURSES, old);
        final String fresh = client.token(COURSES);

        client.invalidate(COURSES, old);

        assertEquals(fresh, client.token(COURSES));
        assertEquals(2, requests.get());
    }

    @Test
    @DisplayName("HU23 #4809: con el token vencido, muchos pedidos a la vez hacen un solo pedido al endpoint")
    void concurrentMissesRequestTheTokenOnce() throws Exception {
        responder.set((exchange, number) -> {
            pause(Duration.ofMillis(100));
            issue(exchange, number);
        });
        final ServiceTokenClient client = client(SECRET);
        final int callers = 8;
        final ExecutorService pool = Executors.newFixedThreadPool(callers);
        try {
            final List<Callable<String>> calls = new ArrayList<>();
            for (int i = 0; i < callers; i++) {
                calls.add(() -> client.token(COURSES));
            }
            for (final Future<String> result : pool.invokeAll(calls, 5, TimeUnit.SECONDS)) {
                assertEquals("token-1", result.get());
            }
        } finally {
            pool.shutdownNow();
        }

        assertEquals(1, requests.get());
    }

    @Test
    @DisplayName("HU23 #4809: un 429 no se reintenta y pasa el Retry-After recibido")
    void tooManyRequestsIsNotRetriedAndKeepsTheWait() {
        responder.set((exchange, number) -> {
            exchange.getResponseHeaders().set(HttpHeaders.RETRY_AFTER, "7");
            respond(exchange, HttpStatus.TOO_MANY_REQUESTS, "{\"type\":\"too-many-attempts\"}");
        });

        final ServiceTokenException ex = assertThrows(ServiceTokenException.class, () -> client(SECRET).token(COURSES));

        assertEquals(Duration.ofSeconds(7), ex.retryAfter().orElseThrow());
        assertEquals(1, requests.get());
    }

    @Test
    @DisplayName("HU23 #4809: un 429 sin Retry-After usable no inventa una espera")
    void tooManyRequestsWithoutAUsableWaitHasNone() {
        responder.set((exchange, number) -> {
            exchange.getResponseHeaders().set(HttpHeaders.RETRY_AFTER, "Wed, 21 Oct 2026 07:28:00 GMT");
            respond(exchange, HttpStatus.TOO_MANY_REQUESTS, "");
        });

        final ServiceTokenException ex = assertThrows(ServiceTokenException.class, () -> client(SECRET).token(COURSES));

        assertTrue(ex.retryAfter().isEmpty());
    }

    @Test
    @DisplayName("HU23 #4809: un 401 o 400 del endpoint es configuracion: no se reintenta y se loguea ERROR sin el secreto")
    void rejectedCredentialsAreNotRetried() {
        final ListAppender<ILoggingEvent> logs = capture();
        try {
            responder.set((exchange, number) -> respond(exchange, HttpStatus.UNAUTHORIZED,
                    "{\"type\":\"invalid-credentials\"}"));
            assertThrows(ServiceTokenException.class, () -> client(SECRET).token(COURSES));
            responder.set((exchange, number) -> respond(exchange, HttpStatus.BAD_REQUEST, "{\"type\":\"validation\"}"));
            assertThrows(ServiceTokenException.class, () -> client(SECRET).token(COURSES));
        } finally {
            release(logs);
        }

        assertEquals(2, requests.get());
        assertEquals(2, logs.list.stream().filter(event -> "ERROR".equals(event.getLevel().toString())).count());
        assertFalse(logs.list.stream().anyMatch(event -> event.getFormattedMessage().contains(SECRET)));
    }

    @Test
    @DisplayName("HU23 #4809: sin secreto no se pide el token y la falla lo dice")
    void withoutSecretTheTokenIsNotRequested() {
        final ServiceTokenException ex = assertThrows(ServiceTokenException.class, () -> client("").token(COURSES));

        assertEquals(0, requests.get());
        assertTrue(ex.getMessage().contains("secreto"), ex.getMessage());
    }

    @Test
    @DisplayName("HU23 #4809: una respuesta sin access_token o sin expires_in no se usa ni se guarda")
    void responseWithoutTokenIsRejected() {
        responder.set((exchange, number) -> respond(exchange, HttpStatus.OK, "{\"token_type\":\"Bearer\",\"expires_in\":300}"));
        final ServiceTokenClient client = client(SECRET);
        assertThrows(ServiceTokenException.class, () -> client.token(COURSES));

        responder.set((exchange, number) -> respond(exchange, HttpStatus.OK, "{\"access_token\":\"x\",\"expires_in\":0}"));
        assertThrows(ServiceTokenException.class, () -> client.token(COURSES));

        assertEquals(2, requests.get(), "una respuesta invalida no queda guardada");
    }

    @Test
    @DisplayName("HU23 #4809: si el endpoint del token no responde, la falla llega en su tiempo limite")
    void slowTokenEndpointEndsWithinItsTimeout() {
        responder.set((exchange, number) -> {
            awaitRelease();
            issue(exchange, number);
        });
        final ServiceTokenClient client = client(SECRET);
        final long start = System.nanoTime();

        assertThrows(ServiceTokenException.class, () -> client.token(COURSES));

        final Duration elapsed = Duration.ofNanos(System.nanoTime() - start);
        assertTrue(elapsed.compareTo(READ_TIMEOUT.plusMillis(700)) < 0, "tardo " + elapsed);
    }

    @Test
    @DisplayName("HU23 #4809: ni la configuracion ni el pedido imprimen el secreto")
    void secretIsNeverPrinted() {
        final ServiceTokenProperties properties = properties(SECRET);

        assertFalse(properties.toString().contains(SECRET), properties.toString());
        assertFalse(ServiceTokenRequest.clientCredentials(CLIENT_ID, SECRET, "s", "a").toString().contains(SECRET));
    }

    private ServiceTokenClient client(final String secret) {
        final ServiceTokenProperties properties = properties(secret);
        final ServiceTokenClientConfig config = new ServiceTokenClientConfig();
        final HttpClient httpClient = config.serviceTokenHttpClient(properties);
        httpClients.add(httpClient);
        return new ServiceTokenClient(properties,
                config.serviceTokenRestClient(RestClient.builder(), httpClient, properties), clock);
    }

    private ServiceTokenProperties properties(final String secret) {
        return new ServiceTokenProperties(gateway, CLIENT_ID, secret, Duration.ofMillis(200), READ_TIMEOUT,
                REFRESH_MARGIN);
    }

    /** Emite un token distinto en cada pedido, como users-service. */
    private static void issue(final HttpExchange exchange, final int number) throws IOException {
        respond(exchange, HttpStatus.OK, "{\"access_token\":\"token-" + number
                + "\",\"token_type\":\"Bearer\",\"expires_in\":" + EXPIRES_IN + "}");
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

    private void awaitRelease() {
        try {
            release.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private static void pause(final Duration duration) {
        try {
            Thread.sleep(duration.toMillis());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private static ListAppender<ILoggingEvent> capture() {
        final Logger logger = (Logger) LoggerFactory.getLogger(ServiceTokenClient.class);
        final ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        return appender;
    }

    private static void release(final ListAppender<ILoggingEvent> appender) {
        ((Logger) LoggerFactory.getLogger(ServiceTokenClient.class)).detachAppender(appender);
    }

    /** Un reloj que el test adelanta a mano, para probar el vencimiento sin esperar. */
    static final class MovableClock extends Clock {

        private Instant now;

        MovableClock(final Instant start) {
            this.now = start;
        }

        void advance(final Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(final ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
