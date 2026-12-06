package com.utn.tpi.roadmap.events;

/**
 * Evento ya registrado en el ledger (ALTA-2).
 * Colisión con el unique de {@code event_id}.
 */
public class DuplicateEventException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * Crea la excepción con el mensaje de error resuelto.
     * @param message texto descriptivo del error
     */
    public DuplicateEventException(String message) {
        super(message);
    }

    /**
     * Crea la excepción con mensaje y causa original.
     * @param message texto descriptivo del error
     * @param cause causa original de la violación
     */
    public DuplicateEventException(String message, Throwable cause) {
        super(message, cause);
    }
}
