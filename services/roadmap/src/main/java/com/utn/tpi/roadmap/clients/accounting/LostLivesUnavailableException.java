package com.utn.tpi.roadmap.clients.accounting;

/**
 * Accounting no respondió las vidas perdidas o respondió algo que no cumple
 * el contrato (HU-25, T-25.2). Quien arma el ranking la atrapa y deja el
 * criterio neutro: nunca llega al cliente ni se toma como "cero vidas perdidas".
 */
public class LostLivesUnavailableException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * Crea el error de indisponibilidad.
     * @param message qué falló
     * @param cause fallo de transporte, token o respuesta de error
     */
    public LostLivesUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
