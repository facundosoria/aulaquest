package com.utn.tpi.roadmap.clients.motor;

import com.utn.tpi.roadmap.common.web.ApiException;
import org.springframework.http.HttpStatus;

/**
 * El Motor no respondió o respondió con error.
 * Existe para que un fallo externo no se confunda con un desafío
 * inexistente: el consumidor tiene que enterarse (HU-01, T-01.1).
 */
public class MotorCatalogUnavailableException extends ApiException {

    private static final long serialVersionUID = 1L;

    /**
     * Crea el error de indisponibilidad.
     * @param cause fallo de transporte o respuesta de error
     */
    public MotorCatalogUnavailableException(Throwable cause) {
        super(HttpStatus.SERVICE_UNAVAILABLE, cause, "motor.catalog-unavailable");
    }
}
