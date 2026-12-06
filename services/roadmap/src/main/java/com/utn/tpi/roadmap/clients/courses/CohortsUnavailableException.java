package com.utn.tpi.roadmap.clients.courses;

import com.utn.tpi.roadmap.common.web.ApiException;
import org.springframework.http.HttpStatus;

/**
 * Courses no respondió el listado de cohortes del docente (F-05). El pool
 * degrada con un 503 explícito: una caída externa no se interpreta como
 * "el docente no tiene cohortes".
 */
public class CohortsUnavailableException extends ApiException {

    private static final long serialVersionUID = 1L;

    /**
     * Crea el error de indisponibilidad.
     * @param cause fallo de transporte, token o respuesta de error
     */
    public CohortsUnavailableException(Throwable cause) {
        super(HttpStatus.SERVICE_UNAVAILABLE, cause, "courses.cohorts-unavailable");
    }
}
