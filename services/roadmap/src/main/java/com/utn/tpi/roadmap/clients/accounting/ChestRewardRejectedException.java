package com.utn.tpi.roadmap.clients.accounting;

/**
 * Accounting rechazó el crédito de forma definitiva: reintentar con los mismos
 * datos daría lo mismo (cuenta inexistente o inactiva, intento repetido o cuerpo
 * inválido). Los 401 y 403 no llegan acá: son de configuración y se reintentan.
 */
public class ChestRewardRejectedException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Código informado por Accounting, o {@code null} si no vino. */
    private final String rejectionCode;

    /**
     * Crea el error de crédito rechazado.
     * @param message qué rechazó Accounting
     * @param code código informado por Accounting
     * @param cause respuesta 4xx original
     */
    public ChestRewardRejectedException(String message, String code, Throwable cause) {
        super(message, cause);
        this.rejectionCode = code;
    }

    /**
     * Código estable del rechazo.
     * @return código informado por Accounting, o {@code null} si no vino
     */
    public String errorCode() {
        return rejectionCode;
    }
}
