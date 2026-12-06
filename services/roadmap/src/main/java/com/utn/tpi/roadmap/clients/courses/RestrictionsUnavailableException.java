package com.utn.tpi.roadmap.clients.courses;

import com.utn.tpi.roadmap.common.web.ApiException;
import org.springframework.http.HttpStatus;

/**
 * Courses no respondió las restricciones de una sección (HU-44, T-44.1).
 * Existe para que una caída externa no se confunda con "sin restricción":
 * eso mostraría una unidad a quien no le corresponde.
 */
public class RestrictionsUnavailableException extends ApiException {

    private static final long serialVersionUID = 1L;

    /**
     * Crea el error de indisponibilidad.
     * @param cause fallo de transporte, token o respuesta de error
     */
    public RestrictionsUnavailableException(Throwable cause) {
        super(HttpStatus.SERVICE_UNAVAILABLE, cause, "courses.restrictions-unavailable");
    }
}
