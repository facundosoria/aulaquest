package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.configs.CoursesClientProperties;
import ar.edu.utn.frc.tup.p4.exceptions.CoursesFailureReason;
import ar.edu.utn.frc.tup.p4.exceptions.CoursesUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.ServiceTokenException;
import ar.edu.utn.frc.tup.p4.models.ServiceTokenGrant;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenUnavailableException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClientException;

import java.time.Duration;
import org.springframework.http.HttpHeaders;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Por aca pasa toda llamada al Tema 02 (Cursos), hecha con el cliente {@code coursesRestClient} (HU23).
 *
 * <p>CA2: el comportamiento ante una falla esta decidido de antemano. Se convierten en
 * {@link CoursesUnavailableException} (503 con {@code Retry-After}, sin autorizar):</p>
 * <ul>
 *   <li>las fallas de transporte: se agoto el tiempo limite de conexion o de lectura, la conexion fue
 *       rechazada o se corto mientras llegaba la respuesta;</li>
 *   <li>los errores 5xx: el gateway responde 503 si Cursos no esta disponible, y un 500 de Cursos
 *       tampoco dice nada sobre lo que preguntamos;</li>
 *   <li>una respuesta que no se puede leer: JSON roto o un {@code Content-Type} inesperado. No confirma
 *       nada, asi que tampoco autoriza;</li>
 *   <li>el breaker abierto: Cursos viene fallando y no se lo llama hasta que pase el
 *       {@code Retry-After};</li>
 *   <li>no se pudo obtener el token de servicio ({@link ServiceTokenException}): Cursos ni se llamo, asi
 *       que el breaker no lo cuenta. Si el endpoint del token pidio esperar (429), se pasa esa espera;</li>
 *   <li>el gateway o Cursos rechazaron nuestro token con 401 (despues de renovarlo una vez) o 403: es un
 *       error de configuracion nuestro (scope, audiencia o cliente), no una respuesta sobre lo que
 *       preguntamos. Se loguea como ERROR y nunca se convierte en 500.</li>
 * </ul>
 * <p>Que cuenta como falla lo decide {@link CoursesFailureReason}, el mismo criterio que usa el breaker.</p>
 *
 * <p>CA3: cada una de esas fallas suma uno en {@value #FAILURES_METRIC}, con la etiqueta
 * {@code reason}; la regla de alerta mira esa metrica. Todas las series se crean en cero al arrancar,
 * para que la alerta tenga contra que comparar desde el primer momento.</p>
 *
 * <p><strong>Los demas 4xx no se tocan, a proposito.</strong> Que significa un 404 depende del endpoint
 * de Cursos: lo interpreta el puerto que hace la consulta. Lo que nunca puede pasar es que un 4xx
 * termine en un "si" por defecto. Un error que no se reconoce tambien se deja pasar tal cual: no se lo
 * disfraza de falla de Cursos.</p>
 *
 * <p>El log nombra solo el motivo y el tipo de falla o el status: la URL lleva ids de usuarios y no se
 * escribe.</p>
 */
@Slf4j
@Component
public final class CoursesCallGuard {

    /** Contador de fallas de las consultas a Cursos; en Prometheus, {@code teoricos_courses_failures_total}. */
    public static final String FAILURES_METRIC = "teoricos.courses.failures";

    /** Etiqueta del contador con el motivo de la falla. */
    public static final String REASON_TAG = "reason";

    /** La configuracion del cliente: de ahi sale el {@code Retry-After}. */
    private final CoursesClientProperties properties;

    /** Corta las llamadas cuando Cursos viene fallando. */
    private final CircuitBreaker circuitBreaker;

    /** El token de servicio con el que se llama a Cursos. */
    private final ServiceTokenProvider tokens;

    /** Un contador por motivo, creados al arrancar. */
    private final Map<CoursesFailureReason, Counter> failures = new EnumMap<>(CoursesFailureReason.class);

    /**
     * Crea el guardian de las llamadas a Cursos.
     *
     * @param settings    la configuracion del cliente hacia Cursos
     * @param breaker     el breaker de Cursos
     * @param tokenProvider proveedor compartido de tokens
     * @param registry    donde se cuentan las fallas
     */
    public CoursesCallGuard(final CoursesClientProperties settings, final CircuitBreaker breaker,
                            final ServiceTokenProvider tokenProvider, final MeterRegistry registry) {
        this.properties = settings;
        this.circuitBreaker = breaker;
        this.tokens = tokenProvider;
        for (final CoursesFailureReason reason : CoursesFailureReason.values()) {
            failures.put(reason, registry.counter(FAILURES_METRIC, REASON_TAG, reason.tag()));
        }
    }

    /**
     * Hace una llamada a Cursos con el token de servicio, protegida por el breaker. Es la que usa el puerto.
     *
     * @param grant   el destino y la operacion del token
     * @param organizationId organization of the persisted resource being queried
     * @param request la llamada, que recibe el token para el header {@code Authorization}
     * @param <T>     lo que devuelve la llamada
     * @return lo que respondio Cursos
     * @throws CoursesUnavailableException si no se pudo obtener el token, el token fue rechazado o la
     *                                     llamada fallo como dice {@link #call(Supplier)}
     */
    public <T> T call(final ServiceTokenGrant grant, final UUID organizationId, final Function<String, T> request) {
        try {
            return call(() -> withToken(grant, organizationId, request));
        } catch (ServiceTokenUnavailableException ex) {
            log.warn("[HU23] No se llamo a Cursos: el proveedor compartido no pudo emitir el token");
            throw unavailable(CoursesFailureReason.TOKEN, ex);
        }
    }

    /**
     * Hace una llamada a Cursos, protegida por el breaker, y traduce sus fallas a un rechazo claro.
     *
     * @param request la llamada, armada con el cliente {@code coursesRestClient}
     * @param <T>     lo que devuelve la llamada
     * @return lo que respondio Cursos
     * @throws CoursesUnavailableException si no respondio a tiempo, no se pudo conectar, respondio 5xx,
     *                                     respondio algo que no se puede leer, el breaker esta abierto, no
     *                                     hubo token o el token fue rechazado (401 o 403)
     */
    public <T> T call(final Supplier<T> request) {
        try {
            return circuitBreaker.executeSupplier(request);
        } catch (CallNotPermittedException ex) {
            log.debug("[HU23] Breaker de Cursos abierto: no se llama");
            throw unavailable(CoursesFailureReason.CIRCUIT_OPEN, ex);
        } catch (ServiceTokenException ex) {
            log.warn("[HU23] No se llamo a Cursos: {}", ex.getMessage());
            throw unavailable(CoursesFailureReason.TOKEN, ex.retryAfter().orElse(properties.retryAfter()), ex);
        } catch (HttpClientErrorException.TooManyRequests ex) {
            // SEG-04: un limite del gateway no describe la salud de Cursos y no se reintenta.
            throw unavailable(CoursesFailureReason.REJECTED, retryAfter(ex.getResponseHeaders()), ex);
        } catch (HttpClientErrorException.Unauthorized | HttpClientErrorException.Forbidden ex) {
            log.error("[HU23] El gateway o Cursos rechazaron nuestro token de servicio con {}: revisar el scope y la "
                    + "audiencia del cliente de servicio", ex.getStatusCode().value());
            throw unavailable(CoursesFailureReason.REJECTED, ex);
        } catch (RestClientException ex) {
            final CoursesFailureReason reason = CoursesFailureReason.of(ex).orElseThrow(() -> ex);
            log.warn("[HU23] La consulta a Cursos fallo ({}): {}", reason.tag(), detail(ex));
            throw unavailable(reason, ex);
        }
    }

    private Duration retryAfter(final HttpHeaders headers) {
        final String value = headers == null ? null : headers.getFirst(HttpHeaders.RETRY_AFTER);
        if (value != null) {
            try {
                final long seconds = Long.parseLong(value.trim());
                if (seconds > 0) {
                    return Duration.ofSeconds(seconds);
                }
            } catch (NumberFormatException invalid) {
                return properties.retryAfter();
            }
        }
        return properties.retryAfter();
    }

    private <T> T withToken(final ServiceTokenGrant grant, final UUID organizationId,
                            final Function<String, T> request) {
        final String token = tokens.token(grant.audience(), List.of(grant.scope()), null, organizationId);
        return request.apply(token);
    }

    private CoursesUnavailableException unavailable(final CoursesFailureReason reason, final Exception cause) {
        return unavailable(reason, properties.retryAfter(), cause);
    }

    private CoursesUnavailableException unavailable(final CoursesFailureReason reason, final Duration retryAfter,
                                                    final Exception cause) {
        failures.get(reason).increment();
        return new CoursesUnavailableException(retryAfter, cause);
    }

    /**
     * Lo que se puede loguear de una falla sin la URL: el status, o el tipo de la causa.
     *
     * @param failure la falla
     * @return el status HTTP o el nombre simple de la causa mas especifica
     */
    private static String detail(final RestClientException failure) {
        if (failure instanceof HttpStatusCodeException status) {
            return Integer.toString(status.getStatusCode().value());
        }
        return failure.getMostSpecificCause().getClass().getSimpleName();
    }
}
