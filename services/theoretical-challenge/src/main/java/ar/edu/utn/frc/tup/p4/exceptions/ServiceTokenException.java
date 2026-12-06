package ar.edu.utn.frc.tup.p4.exceptions;

import java.time.Duration;
import java.util.Optional;

/**
 * HU23: no se pudo obtener el token de servicio para llamar a otro micro.
 *
 * <p>No es una falla del destino: el destino ni siquiera se llamo. Por eso el breaker de Cursos no la
 * cuenta ({@link CoursesFailureReason#of} no la clasifica) y el guardian la informa con su propio
 * motivo, {@code token}. Quien la recibe nunca autoriza: responde 503.</p>
 *
 * <p>El mensaje no lleva el secreto ni el token: solo que paso.</p>
 */
public final class ServiceTokenException extends RuntimeException {

    /** Version del contrato de serializacion de la excepcion. */
    private static final long serialVersionUID = 1L;

    /** Cuanto pidio esperar el endpoint del token (429), o null si no lo dijo. */
    private final Duration requestedWait;

    /**
     * Crea la falla sin espera indicada.
     *
     * @param message que paso, sin datos sensibles
     * @param cause   la falla del pedido, o null si no se llego a pedir
     */
    public ServiceTokenException(final String message, final Throwable cause) {
        this(message, null, cause);
    }

    /**
     * Crea la falla con la espera que pidio el endpoint del token.
     *
     * @param message que paso, sin datos sensibles
     * @param wait    el {@code Retry-After} recibido, o null si no vino
     * @param cause   la falla del pedido
     */
    public ServiceTokenException(final String message, final Duration wait, final Throwable cause) {
        super(message, cause);
        this.requestedWait = wait;
    }

    /**
     * La espera que pidio el endpoint del token, para pasarsela a quien nos llamo.
     *
     * @return el {@code Retry-After} recibido, o vacio si no vino
     */
    public Optional<Duration> retryAfter() {
        return Optional.ofNullable(requestedWait);
    }
}
