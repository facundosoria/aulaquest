package com.utn.tpi.roadmap.clients.auth;

/** El token técnico de Roadmap no pudo obtenerse. */
public class TechnicalTokenUnavailableException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * Crea el error de adquisición del token.
     * @param message detalle sin credenciales
     */
    public TechnicalTokenUnavailableException(String message) {
        super(message);
    }

    /**
     * Crea el error conservando la causa.
     * @param message detalle sin credenciales
     * @param cause fallo original
     */
    public TechnicalTokenUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
