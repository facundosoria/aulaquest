package com.utn.tpi.roadmap.clients.market;

import com.utn.tpi.roadmap.common.web.ApiException;
import org.springframework.http.HttpStatus;

/**
 * Market no pudo confirmar qué skins posee el alumno (caída, timeout, rechazo o
 * respuesta fuera de contrato). Es un 503: sin poder verificar nunca se equipa.
 */
public class MarketRobotSkinsUnavailableException extends ApiException {

    private static final long serialVersionUID = 1L;

    /**
     * Crea el error de indisponibilidad.
     * @param cause fallo de transporte, token o respuesta inutilizable
     */
    public MarketRobotSkinsUnavailableException(Throwable cause) {
        super(HttpStatus.SERVICE_UNAVAILABLE, cause, "market.robot-skins-unavailable");
    }
}
