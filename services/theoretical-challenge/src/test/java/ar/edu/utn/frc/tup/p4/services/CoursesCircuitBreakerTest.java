package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.configs.CoursesCircuitBreakerProperties;
import ar.edu.utn.frc.tup.p4.configs.CoursesClientConfig;
import ar.edu.utn.frc.tup.p4.configs.CoursesClientProperties;
import ar.edu.utn.frc.tup.p4.exceptions.CoursesUnavailableException;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.ResourceAccessException;

import java.net.URI;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

/**
 * HU23-CA3: cuando el breaker deja de llamar a Cursos y cuando vuelve a llamarlo.
 *
 * <p>Se prueba el breaker que arma {@link CoursesClientConfig}, con una ventana chica para no hacer
 * decenas de llamadas; el porcentaje es el de produccion. El paso a "medio abierto" se fuerza con la
 * transicion de Resilience4j en lugar de esperar el {@code Retry-After}: que la espera configurada sea
 * la correcta se verifica aparte.</p>
 */
class CoursesCircuitBreakerTest {

    /** Ventana chica: con 4 llamadas se evalua el porcentaje. */
    private static final int WINDOW = 4;

    /** Cuanto queda abierto: el Retry-After. */
    private static final Duration RETRY_AFTER = Duration.ofSeconds(30);

    private CircuitBreaker breaker;
    private CoursesCallGuard guard;

    @BeforeEach
    void setUp() {
        final CoursesClientProperties properties = new CoursesClientProperties(URI.create("http://api-gateway:8080"),
                Duration.ofMillis(500), Duration.ofSeconds(2), RETRY_AFTER);
        final SimpleMeterRegistry registry = new SimpleMeterRegistry();
        breaker = new CoursesClientConfig().coursesCircuitBreaker(properties,
                new CoursesCircuitBreakerProperties(50, WINDOW), registry);
        guard = new CoursesCallGuard(properties, breaker, mock(ServiceTokenProvider.class), registry);
    }

    @Test
    @DisplayName("HU23-CA3: con fallas por debajo del 50 % el breaker sigue cerrado")
    void fewFailuresDoNotOpenTheBreaker() {
        fail();
        succeed();
        succeed();
        succeed();

        assertEquals(CircuitBreaker.State.CLOSED, breaker.getState());
    }

    @Test
    @DisplayName("HU23-CA3: antes de completar la ventana no se abre, aunque todas hayan fallado")
    void breakerWaitsForAFullWindowBeforeOpening() {
        for (int i = 0; i < WINDOW - 1; i++) {
            fail();
        }

        assertEquals(CircuitBreaker.State.CLOSED, breaker.getState());
    }

    @Test
    @DisplayName("HU23-CA3: con el 50 % de fallas justo se abre")
    void exactlyTheThresholdOpensTheBreaker() {
        fail();
        fail();
        succeed();
        succeed();

        assertEquals(CircuitBreaker.State.OPEN, breaker.getState());
    }

    @Test
    @DisplayName("HU23-CA3: abierto, queda asi el tiempo del Retry-After antes de volver a probar")
    void breakerStaysOpenForTheRetryAfter() {
        final long waitMillis = breaker.getCircuitBreakerConfig().getWaitIntervalFunctionInOpenState().apply(1);

        assertEquals(RETRY_AFTER.toMillis(), waitMillis);
    }

    @Test
    @DisplayName("HU23-CA3: si Cursos vuelve, el breaker se cierra y se lo vuelve a llamar")
    void breakerClosesWhenCoursesRecovers() {
        openTheBreaker();
        breaker.transitionToHalfOpenState();

        final int trialCalls = breaker.getCircuitBreakerConfig().getPermittedNumberOfCallsInHalfOpenState();
        for (int i = 0; i < trialCalls; i++) {
            succeed();
        }

        assertEquals(CircuitBreaker.State.CLOSED, breaker.getState());
        assertEquals("ok", guard.call(() -> "ok"));
    }

    @Test
    @DisplayName("HU23-CA3: si Cursos sigue fallando en la prueba, el breaker se vuelve a abrir")
    void breakerReopensWhenCoursesKeepsFailing() {
        openTheBreaker();
        breaker.transitionToHalfOpenState();

        final int trialCalls = breaker.getCircuitBreakerConfig().getPermittedNumberOfCallsInHalfOpenState();
        for (int i = 0; i < trialCalls; i++) {
            fail();
        }

        assertEquals(CircuitBreaker.State.OPEN, breaker.getState());
    }

    private void openTheBreaker() {
        for (int i = 0; i < WINDOW; i++) {
            fail();
        }
        assertEquals(CircuitBreaker.State.OPEN, breaker.getState());
    }

    private void succeed() {
        guard.call(() -> "ok");
    }

    private void fail() {
        final Supplier<String> timeout = () -> {
            throw new ResourceAccessException("lectura vencida", new HttpTimeoutException("request timed out"));
        };
        assertThrows(CoursesUnavailableException.class, () -> guard.call(timeout));
    }
}
