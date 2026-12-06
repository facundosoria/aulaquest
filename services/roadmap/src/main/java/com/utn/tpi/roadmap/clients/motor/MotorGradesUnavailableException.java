package com.utn.tpi.roadmap.clients.motor;

/**
 * No se pudieron leer las notas del Motor: no respondió, rechazó el pedido
 * o el ámbito supera lo que acepta. El ranking sigue con la nota local y
 * sale DEGRADED; nunca se toma como "sin notas".
 */
@SuppressWarnings("PMD.CommentSize")
public class MotorGradesUnavailableException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * Crea el error con su causa.
     * @param message qué falló
     * @param cause fallo de transporte, de token o respuesta de error
     */
    public MotorGradesUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }

    /**
     * Crea el error sin causa externa.
     * @param message qué falló
     */
    public MotorGradesUnavailableException(String message) {
        super(message);
    }
}
