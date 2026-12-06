package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.configs.CoursesCircuitBreakerProperties;
import ar.edu.utn.frc.tup.p4.configs.CoursesClientConfig;
import ar.edu.utn.frc.tup.p4.configs.CoursesClientProperties;
import ar.edu.utn.frc.tup.p4.configs.ServiceTokenClientConfig;
import ar.edu.utn.frc.tup.p4.configs.ServiceTokenProperties;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.exceptions.CoursesFailureReason;
import ar.edu.utn.frc.tup.p4.exceptions.CoursesUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.ServiceTokenException;
import ar.edu.utn.frc.tup.p4.models.ServiceTokenGrant;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * HU23 (#4809): la llamada a Cursos con el token de servicio, por el guardian, con el cliente y el
 * breaker reales.
 *
 * <p>Un solo servidor HTTP del JDK hace de gateway: atiende el endpoint del token y una ruta propia del
 * test que no representa ningun endpoint real de Cursos. Se prueba que el token viaja en el header,
 * que un 401 renueva el token una sola vez, que un 403 no se reintenta y que una falla del token
 * responde 503 sin contar contra el breaker de Cursos.</p>
 */
class CoursesAuthenticatedCallTest {

    /** Ruta del "Cursos" del test, detras del gateway. */
    private static final String PROBE = "/api/course/probe";

    /** Cuanto se le pide esperar a quien nos llamo, si nadie dijo otra cosa. */
    private static final Duration RETRY_AFTER = Duration.ofSeconds(30);

    /** Tiempo limite de lectura, con margen para el primer pedido de la clase (arranque en frio de la JVM). */
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(1);

    /** Las llamadas que mira el breaker de los tests, para poder llenarlo rapido. */
    private static final int WINDOW = 4;

    private static final ServiceTokenGrant COURSES = new ServiceTokenGrant("course-service", "course.enrollment.read");
    private static final UUID ORGANIZATION = UUID.fromString("11111111-1111-4111-8111-111111111111");

    private final AtomicInteger tokenRequests = new AtomicInteger();
    private final AtomicInteger coursesCalls = new AtomicInteger();
    private final AtomicReference<UUID> tokenOrganization = new AtomicReference<>();

    /** Los {@code Authorization} que recibio Cursos, en orden. */
    private final List<String> authorizations = new ArrayList<>();

    /** Lo que responde el endpoint del token; por defecto, un token nuevo en cada pedido. */
    private final AtomicReference<Responder> token = new AtomicReference<>((exchange, number) ->
            respond(exchange, HttpStatus.OK, "{\"access_token\":\"token-" + number
                    + "\",\"token_type\":\"Bearer\",\"expires_in\":300}"));

    /** Lo que responde Cursos; por defecto, 200. */
    private final AtomicReference<Responder> courses = new AtomicReference<>((exchange, number) ->
            respond(exchange, HttpStatus.OK, "{\"answer\":\"yes\"}"));

    private final MeterRegistry registry = new SimpleMeterRegistry();
    private final List<HttpClient> httpClients = new ArrayList<>();

    private HttpServer server;
    private ExecutorService executor;
    private RestClient coursesClient;
    private CircuitBreaker breaker;
    private CoursesCallGuard guard;

    /** Una respuesta del gateway del test. */
    @FunctionalInterface
    interface Responder {
        void respond(HttpExchange exchange, int number) throws IOException;
    }

    @BeforeEach
    void startFakeGateway() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        executor = Executors.newCachedThreadPool();
        server.setExecutor(executor);
        server.createContext(ServiceTokenClient.TOKEN_PATH,
                exchange -> token.get().respond(exchange, tokenRequests.incrementAndGet()));
        server.createContext(PROBE, exchange -> {
            synchronized (authorizations) {
                authorizations.add(exchange.getRequestHeaders().getFirst(HttpHeaders.AUTHORIZATION));
            }
            courses.get().respond(exchange, coursesCalls.incrementAndGet());
        });
        server.start();

        final URI gateway = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
        final CoursesClientProperties coursesProperties = new CoursesClientProperties(gateway,
                Duration.ofMillis(200), READ_TIMEOUT, RETRY_AFTER);
        final ServiceTokenProperties tokenProperties = new ServiceTokenProperties(gateway,
                "theoretical-challenge-service", "secreto-de-prueba", Duration.ofMillis(200), READ_TIMEOUT,
                Duration.ofSeconds(30));

        final CoursesClientConfig coursesConfig = new CoursesClientConfig();
        final HttpClient coursesHttp = coursesConfig.coursesHttpClient(coursesProperties);
        final ServiceTokenClientConfig tokenConfig = new ServiceTokenClientConfig();
        final HttpClient tokenHttp = tokenConfig.serviceTokenHttpClient(tokenProperties);
        httpClients.add(coursesHttp);
        httpClients.add(tokenHttp);

        coursesClient = coursesConfig.coursesRestClient(RestClient.builder(), coursesHttp, coursesProperties,
                tokenProperties);
        final ServiceTokenClient tokens = new ServiceTokenClient(tokenProperties,
                tokenConfig.serviceTokenRestClient(RestClient.builder(), tokenHttp, tokenProperties),
                Clock.systemUTC());
        breaker = coursesConfig.coursesCircuitBreaker(coursesProperties,
                new CoursesCircuitBreakerProperties(50, WINDOW), registry);
        final ServiceTokenProvider provider = (audience, scopes, onBehalfOf, organizationId) -> {
            tokenOrganization.set(organizationId);
            return tokens.token(new ServiceTokenGrant(audience, scopes.iterator().next()));
        };
        guard = new CoursesCallGuard(coursesProperties, breaker, provider, registry);
    }

    @AfterEach
    void stopFakeGateway() {
        server.stop(0);
        executor.shutdownNow();
        httpClients.forEach(HttpClient::close);
    }

    @Test
    @DisplayName("HU23 #4809: la llamada a Cursos lleva el token propio en Authorization: Bearer")
    void callCarriesTheServiceToken() {
        assertEquals("{\"answer\":\"yes\"}", probe());
        assertEquals("{\"answer\":\"yes\"}", probe());

        assertEquals(List.of("Bearer token-1", "Bearer token-1"), authorizations);
        assertEquals(ORGANIZATION, tokenOrganization.get());
        assertEquals(1, tokenRequests.get(), "el token se reusa entre llamadas");
    }

    @Test
    @DisplayName("HU23 #4809: un 401 de Cursos se rechaza sin reintentar el token compartido")
    void unauthorizedDoesNotRetryWithTheSharedToken() {
        courses.set((exchange, number) -> respond(exchange, number == 1 ? HttpStatus.UNAUTHORIZED : HttpStatus.OK,
                "{\"answer\":\"yes\"}"));

        final CoursesUnavailableException ex = assertThrows(CoursesUnavailableException.class, this::probe);

        assertEquals(List.of("Bearer token-1"), authorizations);
        assertEquals(1, tokenRequests.get());
        assertEquals(1, coursesCalls.get());
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, ex.getStatusCode());
        assertEquals(1.0, failures(CoursesFailureReason.REJECTED));
    }

    @Test
    @DisplayName("HU23 #4809: un segundo 401 no se reintenta mas: 503 por rejected")
    void secondUnauthorizedIsRejected() {
        courses.set((exchange, number) -> respond(exchange, HttpStatus.UNAUTHORIZED, ""));

        final CoursesUnavailableException ex = assertThrows(CoursesUnavailableException.class, this::probe);

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, ex.getStatusCode());
        assertEquals(1, coursesCalls.get(), "el proveedor compartido no expone invalidacion de token");
        assertEquals(1.0, failures(CoursesFailureReason.REJECTED));
    }

    @Test
    @DisplayName("HU23 #4809: un 403 de Cursos no se reintenta: 503 por rejected")
    void forbiddenIsNotRetried() {
        courses.set((exchange, number) -> respond(exchange, HttpStatus.FORBIDDEN, ""));

        final CoursesUnavailableException ex = assertThrows(CoursesUnavailableException.class, this::probe);

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, ex.getStatusCode());
        assertEquals(1, coursesCalls.get());
        assertEquals(1, tokenRequests.get());
        assertEquals(1.0, failures(CoursesFailureReason.REJECTED));
    }

    @Test
    @DisplayName("HU23 #4809: si el endpoint del token pide esperar (429), el 503 pasa esa espera y Cursos no se llama")
    void tokenRateLimitIsPassedOn() {
        token.set((exchange, number) -> {
            exchange.getResponseHeaders().set(HttpHeaders.RETRY_AFTER, "7");
            respond(exchange, HttpStatus.TOO_MANY_REQUESTS, "");
        });

        final CoursesUnavailableException ex = assertThrows(CoursesUnavailableException.class, this::probe);

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, ex.getStatusCode());
        assertEquals("7", ex.getHeaders().getFirst(HttpHeaders.RETRY_AFTER));
        assertEquals(0, coursesCalls.get());
        assertEquals(1.0, failures(CoursesFailureReason.TOKEN));
    }

    @Test
    @DisplayName("HU23 #4809: si el token falla sin indicar espera, el 503 usa el Retry-After configurado")
    void tokenFailureUsesTheConfiguredWait() {
        token.set((exchange, number) -> respond(exchange, HttpStatus.SERVICE_UNAVAILABLE, ""));

        final CoursesUnavailableException ex = assertThrows(CoursesUnavailableException.class, this::probe);

        assertEquals("30", ex.getHeaders().getFirst(HttpHeaders.RETRY_AFTER));
        assertInstanceOf(ServiceTokenException.class, ex.getCause());
    }

    @Test
    @DisplayName("HU23-CA3 #4809: las fallas del token no abren el breaker de Cursos, pero se cuentan")
    void tokenFailuresDoNotOpenTheCoursesBreaker() {
        token.set((exchange, number) -> respond(exchange, HttpStatus.SERVICE_UNAVAILABLE, ""));

        for (int i = 0; i < WINDOW * 2; i++) {
            assertThrows(CoursesUnavailableException.class, this::probe);
        }

        assertEquals(CircuitBreaker.State.CLOSED, breaker.getState());
        assertEquals(WINDOW * 2, failures(CoursesFailureReason.TOKEN));
        assertEquals(0.0, failures(CoursesFailureReason.CONNECTION));
        assertEquals(0, coursesCalls.get());
    }

    private String probe() {
        return guard.call(COURSES, ORGANIZATION, bearer -> coursesClient.get()
                .uri(PROBE)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + bearer)
                .retrieve()
                .body(String.class));
    }

    private double failures(final CoursesFailureReason reason) {
        return registry.get(CoursesCallGuard.FAILURES_METRIC)
                .tag(CoursesCallGuard.REASON_TAG, reason.tag())
                .counter()
                .count();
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
