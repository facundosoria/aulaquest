package com.utn.tpi.roadmap.clients.accounting;

/**
 * No se sabe si Accounting acreditó: timeout, 5xx, token no disponible o scope
 * sin habilitar. El premio sigue pendiente y se reintenta con el mismo intento.
 */
public class ChestRewardUnavailableException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * Crea el error de indisponibilidad.
     * @param message qué falló
     * @param cause fallo de transporte, token o respuesta de error
     */
    public ChestRewardUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
