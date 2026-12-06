package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.exceptions.CoursesFailureReason;
import ar.edu.utn.frc.tup.p4.exceptions.ServiceTokenException;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenUnavailableException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.micrometer.tagged.TaggedCircuitBreakerMetrics;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;

/**
 * El cliente HTTP hacia el Tema 02 (Cursos y Matricula), con sus propios tiempos limite (HU23-CA1).
 *
 * <p>Es el cliente por destino que pide {@link HttpClientConfig}: la direccion y los tiempos son de
 * Cursos y no se comparten con ningun otro grupo. Se arma sobre el {@code RestClient.Builder} que
 * inyecta Spring, asi la llamada sigue llevando el {@code X-Request-Id} y el {@code traceparent} de la
 * request que entro.</p>
 *
 * <p>Que hacer con una falla (timeout, conexion rechazada, 5xx) no se decide aca sino en
 * {@code CoursesCallGuard}, por donde pasa toda llamada hecha con este cliente, protegida por el
 * breaker que tambien se arma aca.</p>
 */
@Slf4j
@Configuration(proxyBeanMethods = false)
public final class CoursesClientConfig {

    /** Nombre del breaker: es la etiqueta {@code name} de sus metricas y la que usa la regla de alerta. */
    public static final String COURSES_BREAKER = "courses";

    /**
     * La conexion HTTP hacia Cursos, con su tiempo limite para conectar.
     *
     * <p>Es un bean propio porque el {@code HttpClient} del JDK guarda conexiones y hilos: Spring lo
     * cierra al apagar la aplicacion.</p>
     *
     * <p>Se fuerza HTTP/1.1: el cliente del JDK por defecto intenta pasar a HTTP/2 con un
     * {@code Upgrade} en cada request sin TLS, y no queremos depender de como lo trate el gateway.</p>
     *
     * @param properties los tiempos limite
     * @return la conexion hacia Cursos
     */
    @Bean(destroyMethod = "close")
    public HttpClient coursesHttpClient(final CoursesClientProperties properties) {
        return HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(properties.connectTimeout())
                .build();
    }

    /**
     * El cliente hacia Cursos, apuntado al gateway.
     *
     * <p>Antes de armarlo comprueba que pedir el token y consultar a Cursos quepan juntos en el corte del
     * gateway: si no, el servicio no arranca.</p>
     *
     * @param builder    el builder de Spring, que trae la correlacion y la traza
     * @param httpClient la conexion hacia Cursos
     * @param properties la direccion del gateway y el tiempo limite de lectura
     * @param token      los tiempos limite del pedido del token
     * @return el cliente hacia Cursos
     */
    @Bean
    public RestClient coursesRestClient(final RestClient.Builder builder,
                                        @Qualifier("coursesHttpClient") final HttpClient httpClient,
                                        final CoursesClientProperties properties, final ServiceTokenProperties token) {
        properties.requireRoomForToken(token);
        final JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(properties.readTimeout());
        return builder
                .baseUrl(properties.gatewayUrl().toString())
                .requestFactory(requestFactory)
                .build();
    }

    /**
     * El breaker de las llamadas a Cursos (HU23-CA3).
     *
     * <p>Cuenta como falla lo mismo que {@code CoursesCallGuard} convierte en 503, con el mismo criterio
     * ({@link CoursesFailureReason}): la falla de transporte, el 5xx y la respuesta que no se puede leer.
     * Un 4xx no cuenta ni a favor ni en contra: Cursos contesto, y que significa la respuesta lo decide el
     * puerto. Tampoco cuenta no tener token: Cursos no se llamo. Corre en el mismo hilo que la request, asi la llamada conserva el
     * {@code X-Request-Id} del MDC, y no agrega otro tiempo limite: el de lectura es el unico.</p>
     *
     * <p>Sus metricas ({@code resilience4j.circuitbreaker.*}, con {@code name="courses"}) salen por
     * {@code /actuator/prometheus}, y cada cambio de estado queda en el log.</p>
     *
     * @param properties cuanto queda abierto antes de volver a probar: el {@code Retry-After}
     * @param breaker    cuando se abre
     * @param registry   donde se publican sus metricas
     * @return el breaker de Cursos
     */
    @Bean
    public CircuitBreaker coursesCircuitBreaker(final CoursesClientProperties properties,
                                                final CoursesCircuitBreakerProperties breaker,
                                                final MeterRegistry registry) {
        final CircuitBreakerConfig config = CircuitBreakerConfig.custom()
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(breaker.slidingWindowSize())
                .minimumNumberOfCalls(breaker.slidingWindowSize())
                .failureRateThreshold(breaker.failureRateThreshold())
                .waitDurationInOpenState(properties.retryAfter())
                .recordException(CoursesFailureReason::isCoursesFailure)
                .ignoreExceptions(HttpClientErrorException.class, ServiceTokenException.class, ServiceTokenUnavailableException.class)
                .build();
        final CircuitBreakerRegistry breakers = CircuitBreakerRegistry.of(config);
        TaggedCircuitBreakerMetrics.ofCircuitBreakerRegistry(breakers).bindTo(registry);
        final CircuitBreaker coursesBreaker = breakers.circuitBreaker(COURSES_BREAKER);
        coursesBreaker.getEventPublisher().onStateTransition(event ->
                log.warn("[HU23] El breaker de Cursos paso de {} a {}",
                        event.getStateTransition().getFromState(), event.getStateTransition().getToState()));
        return coursesBreaker;
    }
}
