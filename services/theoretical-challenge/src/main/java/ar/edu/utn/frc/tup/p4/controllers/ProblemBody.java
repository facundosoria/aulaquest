package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.common.FieldErrorApi;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Arma el cuerpo {@code application/problem+json} de todo error (issue #93).
 *
 * <p>Lo usan {@link ApiExceptionHandler} y {@code AccessDeniedResponse}, para que los 401 y 403
 * de la seguridad no tengan una forma distinta (regla 9: sin huecos). {@code message} y {@code error} se
 * conservan con el formato de siempre; {@code detail} lleva el mismo texto que {@code message}.</p>
 */
public final class ProblemBody {

    /** El {@code type} de RFC 9457 cuando no hay un URI propio: ya no identifica el error. */
    static final String ABOUT_BLANK = "about:blank";

    private ProblemBody() {
    }

    /**
     * Arma el cuerpo de un error.
     *
     * @param now     el instante del error
     * @param status  el status HTTP de la respuesta
     * @param code    el codigo estable
     * @param message el texto publico, sin datos internos
     * @param params  los datos variables; vacio si no hay
     * @param errors  los campos invalidos; vacio si no es un error de validacion
     * @return el cuerpo completo
     */
    public static ErrorApi of(final Instant now, final HttpStatus status, final TheoryErrorCode code,
                              final String message, final Map<String, Object> params,
                              final List<FieldErrorApi> errors) {
        return of(now, status, code, message, params, errors, ABOUT_BLANK);
    }

    /**
     * Arma un error con un tipo RFC 9457 explicitamente declarado por el contrato de plataforma.
     *
     * @param now el instante del error
     * @param status el status HTTP de la respuesta
     * @param code el codigo estable
     * @param message el texto publico
     * @param params los datos variables
     * @param errors los campos invalidos
     * @param type el URI absoluto del tipo de error
     * @return el cuerpo completo
     */
    public static ErrorApi of(final Instant now, final HttpStatus status, final TheoryErrorCode code,
                              final String message, final Map<String, Object> params,
                              final List<FieldErrorApi> errors, final String type) {
        // valueOf y no la constante: en Spring 7 el 422 recibido como UNPROCESSABLE_ENTITY conserva la frase vieja.
        final HttpStatus resolved = HttpStatus.valueOf(status.value());
        return ErrorApi.builder()
                .type(type)
                .title(resolved.getReasonPhrase())
                .status(resolved.value())
                .detail(message)
                .instance(currentPath())
                .code(code.name())
                .params(params)
                .errors(errors)
                .timestamp(now.toString())
                .error(resolved.getReasonPhrase())
                .message(message)
                .build();
    }

    /**
     * La ruta del pedido en curso, o {@code null} si el error no sale de un pedido (un test unitario).
     *
     * @return la ruta sin query string
     */
    private static String currentPath() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            final HttpServletRequest request = attributes.getRequest();
            return request.getRequestURI();
        }
        return null;
    }
}
