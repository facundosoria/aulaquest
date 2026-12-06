package ar.edu.utn.frc.tup.p4.exceptions;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;

/**
 * HU23-CA2: el Tema 02 (Cursos) no respondio a tiempo, no se pudo conectar o respondio con un error
 * propio (5xx).
 *
 * <p>Que hace el sistema en ese caso esta decidido de antemano y no queda librado al momento: la
 * operacion que dependia de la consulta se rechaza con 503 y {@code Retry-After}, y nunca se toma un
 * valor por defecto. Una pertenencia que no se pudo confirmar no autoriza nada: es preferible un
 * "reintenta en unos segundos" a dejar pasar a quien no corresponde.</p>
 *
 * <p>El mensaje no lleva detalle de la falla ni ids: lo que paso queda en el log.</p>
 */
public final class CoursesUnavailableException extends ResponseStatusException {

    /** Mensaje publico: que paso y que hacer, sin detalle interno. */
    public static final String MESSAGE = "el servicio de cursos no respondio a tiempo; reintenta en unos segundos";

    /** Version del contrato de serializacion de la excepcion. */
    private static final long serialVersionUID = 1L;

    /** Cuantos segundos se le pide esperar a quien nos llamo. */
    private final long waitSeconds;

    /**
     * Crea el rechazo.
     *
     * @param retryAfter cuanto se le pide esperar a quien nos llamo
     * @param cause      la falla de la llamada a Cursos
     */
    public CoursesUnavailableException(final Duration retryAfter, final Throwable cause) {
        super(HttpStatus.SERVICE_UNAVAILABLE, MESSAGE, cause);
        this.waitSeconds = retryAfter.toSeconds();
    }

    /**
     * Cuantos segundos se le pide esperar a quien nos llamo, el mismo valor del {@code Retry-After}.
     *
     * @return los segundos, para {@code params.retryAfterSeconds} (issue #93)
     */
    public long retryAfterSeconds() {
        return waitSeconds;
    }

    /**
     * Los headers de la respuesta: el {@code Retry-After}, que la RFC 9110 preve para un 503.
     *
     * @return headers con el {@code Retry-After} en segundos
     */
    @Override
    public HttpHeaders getHeaders() {
        final HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.RETRY_AFTER, Long.toString(waitSeconds));
        return headers;
    }
}
