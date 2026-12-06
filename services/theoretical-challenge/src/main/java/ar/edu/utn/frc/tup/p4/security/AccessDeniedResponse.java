package ar.edu.utn.frc.tup.p4.security;

import ar.edu.utn.frc.tup.p4.controllers.ProblemBody;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.time.Clock;
import java.util.List;
import java.util.Map;

/**
 * Contesta 401 y 403 con el mismo {@link ErrorApi} que devuelve el resto del API.
 *
 * <p>Existe por dos razones. La primera es que sin un entry point propio Spring
 * Security contesta 403 a una request que ni siquiera trajo identidad, y ahi
 * corresponde 401: 401 es "no se quien sos", 403 es "se quien sos y no podes".
 * La diferencia le importa a quien nos llama, porque una se arregla mandando los
 * headers y la otra no.</p>
 *
 * <p>La segunda es el formato: el esqueleto de catedra contesta {@link ErrorApi}
 * y Spring Security, librado a su suerte, contesta otra cosa. Dos formatos de
 * error en el mismo servicio es una molestia para el que lo consume.</p>
 *
 * <p>Los mensajes son deliberadamente secos. No decimos que header falto ni que
 * rol hacia falta: eso le dice a quien esta probando exactamente que inventar.</p>
 */
@Component
public final class AccessDeniedResponse implements AuthenticationEntryPoint, AccessDeniedHandler {

    /** Serializa el cuerpo del error: el JsonMapper (Jackson 3) del resto del API. */
    private final JsonMapper objectMapper;

    /** El reloj de la aplicacion, el mismo del resto de los errores (AGENTS 6.5). */
    private final Clock clock;

    /** Registro de metricas de Prometheus. */
    private final MeterRegistry meterRegistry;

    /**
     * Crea el handler.
     *
     * @param mapper el JsonMapper de la aplicacion
     * @param appClock el reloj UTC de la aplicacion
     * @param registry registro de metricas
     */
    public AccessDeniedResponse(final JsonMapper mapper, final Clock appClock, final MeterRegistry registry) {
        this.objectMapper = mapper;
        this.clock = appClock;
        this.meterRegistry = registry;
    }

    @Override
    public void commence(final HttpServletRequest request,
                         final HttpServletResponse response,
                         final AuthenticationException authException) throws IOException {
        respond(response, HttpStatus.UNAUTHORIZED, TheoryErrorCode.UNAUTHENTICATED, "Falta la identidad de quien llama",
                Map.of());
    }

    @Override
    public void handle(final HttpServletRequest request,
                       final HttpServletResponse response,
                       final AccessDeniedException accessDeniedException) throws IOException {
        meterRegistry.counter("teoricos.access.denied", "reason", "role").increment();
        respond(response, HttpStatus.FORBIDDEN, TheoryErrorCode.FORBIDDEN, "No tenes permiso para esta operacion",
                Map.of("reason", "role"));
    }

    /**
     * SEC-01: el pedido no vino del gateway. Mismo mensaje seco que un rol que falta, para no contarle a quien
     * prueba que lo que lo freno fue la red.
     *
     * @param response la respuesta
     * @throws IOException si no se puede escribir
     */
    public void untrustedSource(final HttpServletResponse response) throws IOException {
        respond(response, HttpStatus.FORBIDDEN, TheoryErrorCode.FORBIDDEN, "No tenes permiso para esta operacion",
                Map.of());
    }

    private void respond(final HttpServletResponse response,
                         final HttpStatus status,
                         final TheoryErrorCode code,
                         final String message,
                         final Map<String, Object> params) throws IOException {
        final ErrorApi body = ProblemBody.of(clock.instant(), status, code, message, params, List.of());
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.getWriter().write(objectMapper.writeValueAsString(body));
    }
}
