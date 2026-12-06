package com.utn.tpi.roadmap.clients.accounting;

/**
 * Accounting respondió, pero rechazó la consulta de vidas perdidas con un 4xx
 * que no es cuenta ausente ni transitorio. Extiende la indisponibilidad para
 * que el ranking degrade igual, y permite distinguir un rechazo de una caída.
 */
public class LostLivesRejectedException extends LostLivesUnavailableException {

    private static final long serialVersionUID = 1L;

    /**
     * Crea el error de consulta rechazada.
     * @param message qué rechazó Accounting, con su error y request_id
     * @param cause respuesta 4xx original
     */
    public LostLivesRejectedException(String message, Throwable cause) {
        super(message, cause);
    }
}
