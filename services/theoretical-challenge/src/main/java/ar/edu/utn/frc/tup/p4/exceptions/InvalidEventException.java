package ar.edu.utn.frc.tup.p4.exceptions;

/**
 * Un evento de un tipo que este servicio consume llego con campos que no se pueden leer.
 *
 * <p>Reintentarlo no lo arregla, pero descartarlo lo pierde: el error handler de Kafka lo manda directo
 * a la DLT, sin reintentos, para corregirlo y reinyectarlo. El mensaje es fijo y nunca lleva el payload.</p>
 */
public final class InvalidEventException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * @param reason el campo o la regla que no se cumple, sin datos del evento
     */
    public InvalidEventException(final String reason) {
        super(reason);
    }

    /**
     * @param reason el campo o la regla que no se cumple, sin datos del evento
     * @param cause  el error de lectura, para el log del servicio; la DLT no lleva stacktraces
     */
    public InvalidEventException(final String reason, final Throwable cause) {
        super(reason, cause);
    }
}
