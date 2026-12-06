package com.utn.tpi.roadmap.clients.inventory;

import com.utn.tpi.roadmap.common.web.ApiException;
import org.springframework.http.HttpStatus;

/**
 * Accounting no respondió (timeout, conexión rechazada), respondió 5xx o
 * una respuesta inutilizable, y no existe una entrada vigente en caché. Es
 * un 503 técnico, nunca {@code no_lives}. Un 4xx no es indisponibilidad:
 * ver {@link InventoryRequestRejectedException}.
 */
public class InventoryUnavailableException extends ApiException {

    private static final long serialVersionUID = 1L;

    /**
     * Crea el error de indisponibilidad.
     * @param cause fallo de transporte o respuesta inutilizable
     */
    public InventoryUnavailableException(Throwable cause) {
        super(HttpStatus.SERVICE_UNAVAILABLE, cause, "inventory.unavailable");
    }
}
