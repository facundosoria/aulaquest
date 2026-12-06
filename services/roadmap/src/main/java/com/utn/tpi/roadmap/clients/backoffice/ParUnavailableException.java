package com.utn.tpi.roadmap.clients.backoffice;

import com.utn.tpi.roadmap.common.web.ApiException;
import org.springframework.http.HttpStatus;

/**
 * Backoffice no respondió o devolvió un PAR inválido.
 * Existe para que un fallo externo no se confunda con un valor por defecto:
 * los parámetros no se hardcodean, el consumidor tiene que enterarse.
 */
public class ParUnavailableException extends ApiException {

    private static final long serialVersionUID = 1L;

    /**
     * Crea el error de indisponibilidad.
     * @param cause fallo de transporte, respuesta de error o valor inválido
     */
    public ParUnavailableException(Throwable cause) {
        super(HttpStatus.SERVICE_UNAVAILABLE, cause, "backoffice.par-unavailable");
    }

    /**
     * Crea el error con un detalle para el log.
     * @param detail qué falló
     */
    public ParUnavailableException(String detail) {
        super(HttpStatus.SERVICE_UNAVAILABLE, new IllegalStateException(detail), "backoffice.par-unavailable");
    }
}
