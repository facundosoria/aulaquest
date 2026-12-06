package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.configs.CoursesCircuitBreakerProperties;
import ar.edu.utn.frc.tup.p4.configs.CoursesClientConfig;
import ar.edu.utn.frc.tup.p4.configs.CoursesClientProperties;
import ar.edu.utn.frc.tup.p4.exceptions.CoursesFailureReason;
import ar.edu.utn.frc.tup.p4.exceptions.CoursesUnavailableException;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.http.MockHttpInputMessage;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.UnknownContentTypeException;

import java.io.EOFException;
import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.nio.channels.ClosedChannelException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/**
 * HU23-CA3 y escenario 3: cada falla de la consulta al Tema 02 queda registrada como metrica, y las
 * fallas sostenidas abren el breaker y disparan la alerta.
 *
 * <p>Las llamadas se simulan con las mismas excepciones que tira el {@code RestClient}: el
 * comportamiento HTTP real (timeouts, conexion, 5xx) ya lo prueba {@link CoursesCallGuardTest}. Aca
 * importa que se cuente, y con los nombres que lee la regla de alerta. El registro es el de Prometheus
 * de verdad, asi el texto que se revisa es el mismo que publica {@code /actuator/prometheus}.</p>
 */
class CoursesFailureMetricsTest {

    /** Ventana chica para abrir el breaker en pocas llamadas; el porcentaje es el de produccion. */
    private static final int WINDOW = 4;

    /** Regla de alerta versionada en el repo. */
    private static final Path ALERT_RULES = Path.of("monitoring", "prometheus", "hu23-courses-alerts.yml");

    private PrometheusMeterRegistry registry;
    private CircuitBreaker breaker;
    private CoursesCallGuard guard;

    @BeforeEach
    void setUp() {
        final CoursesClientProperties properties = new CoursesClientProperties(URI.create("http://api-gateway:8080"),
                Duration.ofMillis(500), Duration.ofSeconds(2), Duration.ofSeconds(30));
        registry = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        breaker = new CoursesClientConfig().coursesCircuitBreaker(properties,
                new CoursesCircuitBreakerProperties(50, WINDOW), registry);
        guard = new CoursesCallGuard(properties, breaker, mock(ServiceTokenProvider.class), registry);
    }

    @Test
    @DisplayName("HU23-CA3: todas las series de fallas existen en cero desde el arranque")
    void failureSeriesStartAtZero() {
        for (final CoursesFailureReason reason : CoursesFailureReason.values()) {
            assertEquals(0.0, failures(reason), reason.tag());
        }
    }

    @Test
    @DisplayName("HU23-CA3 escenario 3: cada falla suma uno en su motivo")
    void eachFailureIsCountedByReason() {
        fail(() -> {
            throw new ResourceAccessException("lectura vencida", new HttpTimeoutException("request timed out"));
        });
        fail(() -> {
            throw new ResourceAccessException("sin conexion", new ConnectException("Connection refused"));
        });
        fail(() -> {
            throw HttpServerErrorException.create(HttpStatus.SERVICE_UNAVAILABLE, "Service Unavailable",
                    null, null, null);
        });

        assertEquals(1.0, failures(CoursesFailureReason.TIMEOUT));
        assertEquals(1.0, failures(CoursesFailureReason.CONNECTION));
        assertEquals(1.0, failures(CoursesFailureReason.SERVER_ERROR));
        assertEquals(0.0, failures(CoursesFailureReason.CIRCUIT_OPEN));
    }

    @Test
    @DisplayName("HU23-CA3: el tiempo limite de conexion tambien cuenta como timeout")
    void connectTimeoutIsCountedAsTimeout() {
        fail(() -> {
            throw new ResourceAccessException("conexion vencida", new HttpConnectTimeoutException("HTTP connect timed out"));
        });

        assertEquals(1.0, failures(CoursesFailureReason.TIMEOUT));
        assertEquals(0.0, failures(CoursesFailureReason.CONNECTION));
    }

    @Test
    @DisplayName("HU23-CA3: un SocketTimeoutException, aunque venga anidado, cuenta como timeout")
    void nestedSocketTimeoutIsCountedAsTimeout() {
        fail(() -> {
            throw new ResourceAccessException("lectura vencida",
                    new IOException("fallo de lectura", new SocketTimeoutException("Read timed out")));
        });

        assertEquals(1.0, failures(CoursesFailureReason.TIMEOUT));
        assertEquals(0.0, failures(CoursesFailureReason.CONNECTION));
    }

    @Test
    @DisplayName("HU23-CA3: una conexion cortada cuenta como connection, no como timeout")
    void closedConnectionIsCountedAsConnection() {
        fail(() -> {
            throw new ResourceAccessException("conexion cortada", new ClosedChannelException());
        });

        assertEquals(1.0, failures(CoursesFailureReason.CONNECTION));
        assertEquals(0.0, failures(CoursesFailureReason.TIMEOUT));
    }

    @Test
    @DisplayName("HU23-CA2: un 200 con un cuerpo que no se puede leer es 503 y cuenta como invalid_response")
    void unreadableBodyIsCountedAsInvalidResponse() {
        fail(() -> {
            throw new RestClientException("Error while extracting response",
                    new HttpMessageNotReadableException("JSON roto", new MockHttpInputMessage(new byte[0])));
        });

        assertEquals(1.0, failures(CoursesFailureReason.INVALID_RESPONSE));
    }

    @Test
    @DisplayName("HU23-CA2: un Content-Type inesperado (por ejemplo una pagina HTML) cuenta como invalid_response")
    void unexpectedContentTypeIsCountedAsInvalidResponse() {
        fail(() -> {
            throw new UnknownContentTypeException(String.class, MediaType.TEXT_HTML, HttpStatus.OK, "OK",
                    new HttpHeaders(), "<html></html>".getBytes(StandardCharsets.UTF_8));
        });

        assertEquals(1.0, failures(CoursesFailureReason.INVALID_RESPONSE));
    }

    @Test
    @DisplayName("HU23-CA2: si la conexion se corta mientras llega el cuerpo, es 503 por connection")
    void connectionCutWhileReadingTheBodyIsCountedAsConnection() {
        fail(() -> {
            throw new RestClientException("Error while extracting response", new IOException("conexion cerrada"));
        });

        assertEquals(1.0, failures(CoursesFailureReason.CONNECTION));
        assertEquals(0.0, failures(CoursesFailureReason.INVALID_RESPONSE));
    }

    @Test
    @DisplayName("HU23-CA2: si la conexion se corta mientras Jackson lee el cuerpo, es connection y no invalid_response")
    void connectionCutWhileJacksonReadsIsCountedAsConnection() {
        fail(() -> {
            throw new RestClientException("Error while extracting response", new HttpMessageNotReadableException(
                    "no se pudo leer", new EOFException("fin inesperado"), new MockHttpInputMessage(new byte[0])));
        });

        assertEquals(1.0, failures(CoursesFailureReason.CONNECTION));
        assertEquals(0.0, failures(CoursesFailureReason.INVALID_RESPONSE));
    }

    @Test
    @DisplayName("HU23-CA2: si se agota el tiempo mientras llega el cuerpo, es 503 por timeout")
    void timeoutWhileReadingTheBodyIsCountedAsTimeout() {
        fail(() -> {
            throw new RestClientException("Error while extracting response", new HttpTimeoutException("timed out"));
        });

        assertEquals(1.0, failures(CoursesFailureReason.TIMEOUT));
    }

    @Test
    @DisplayName("HU23-CA2: un error que no se reconoce no se disfraza de falla de Cursos: pasa tal cual")
    void unknownErrorPassesThroughUnchanged() {
        final RestClientException unknown = new RestClientException("algo que no es de Cursos");

        final RestClientException thrown = assertThrows(RestClientException.class, () -> guard.call(() -> {
            throw unknown;
        }));

        assertSame(unknown, thrown);
        for (final CoursesFailureReason reason : CoursesFailureReason.values()) {
            assertEquals(0.0, failures(reason), reason.tag());
        }
    }

    @Test
    @DisplayName("HU23-CA3: respuestas ilegibles sostenidas abren el breaker, igual que una caida")
    void sustainedUnreadableResponsesOpenTheBreaker() {
        for (int i = 0; i < WINDOW; i++) {
            fail(() -> {
                throw new RestClientException("Error while extracting response",
                        new HttpMessageNotReadableException("JSON roto", new MockHttpInputMessage(new byte[0])));
            });
        }

        assertEquals(CircuitBreaker.State.OPEN, breaker.getState());
    }

    @Test
    @DisplayName("HU23-CA3: un 4xx no es una falla de Cursos: no se cuenta ni abre el breaker")
    void clientErrorIsNotAFailure() {
        for (int i = 0; i < WINDOW * 2; i++) {
            assertThrows(HttpClientErrorException.class, () -> guard.call(() -> {
                throw HttpClientErrorException.create(HttpStatus.NOT_FOUND, "Not Found", null, null, null);
            }));
        }

        for (final CoursesFailureReason reason : CoursesFailureReason.values()) {
            assertEquals(0.0, failures(reason), reason.tag());
        }
        assertEquals(CircuitBreaker.State.CLOSED, breaker.getState());
    }

    @Test
    @DisplayName("HU23-CA3 escenario 3: fallas sostenidas abren el breaker y no se vuelve a llamar a Cursos")
    void sustainedFailuresOpenTheBreaker() {
        final AtomicInteger callsToCourses = new AtomicInteger();
        final Supplier<String> failing = () -> {
            callsToCourses.incrementAndGet();
            throw new ResourceAccessException("lectura vencida", new HttpTimeoutException("request timed out"));
        };

        for (int i = 0; i < WINDOW; i++) {
            fail(failing);
        }
        assertEquals(CircuitBreaker.State.OPEN, breaker.getState());

        final CoursesUnavailableException rejected = assertThrows(CoursesUnavailableException.class,
                () -> guard.call(failing));

        assertEquals(WINDOW, callsToCourses.get(), "con el breaker abierto no se llama a Cursos");
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, rejected.getStatusCode());
        assertEquals(WINDOW, failures(CoursesFailureReason.TIMEOUT));
        assertEquals(1.0, failures(CoursesFailureReason.CIRCUIT_OPEN));
    }

    @Test
    @DisplayName("HU23-CA3: /actuator/prometheus publica las series que lee la regla de alerta")
    void prometheusExposesTheSeriesTheAlertRuleReads() {
        for (int i = 0; i < WINDOW; i++) {
            fail(() -> {
                throw new ResourceAccessException("lectura vencida", new HttpTimeoutException("request timed out"));
            });
        }

        final String scrape = registry.scrape();

        assertTrue(scrape.contains("teoricos_courses_failures_total{reason=\"timeout\"} 4.0"), scrape);
        assertTrue(scrape.contains("resilience4j_circuitbreaker_state{name=\"courses\",state=\"open\"} 1.0"), scrape);
    }

    @Test
    @DisplayName("HU23-CA3: la regla de alerta usa los nombres que publica la aplicacion")
    void alertRuleReadsTheMetricsTheApplicationPublishes() throws IOException {
        final String rules = Files.readString(ALERT_RULES);
        final String scrape = registry.scrape();

        assertTrue(scrape.contains("teoricos_courses_failures_total{"), scrape);
        assertTrue(rules.contains("increase(teoricos_courses_failures_total{reason!=\"circuit_open\"}[5m])"), rules);
        assertTrue(rules.contains("resilience4j_circuitbreaker_state{name=\"" + CoursesClientConfig.COURSES_BREAKER
                + "\", state=\"open\"}"), rules);
        assertTrue(scrape.contains("reason=\"" + CoursesFailureReason.CIRCUIT_OPEN.tag() + "\""), scrape);
    }

    private void fail(final Supplier<String> call) {
        assertThrows(CoursesUnavailableException.class, () -> guard.call(call));
    }

    private double failures(final CoursesFailureReason reason) {
        return registry.get(CoursesCallGuard.FAILURES_METRIC)
                .tag(CoursesCallGuard.REASON_TAG, reason.tag())
                .counter()
                .count();
    }
}
