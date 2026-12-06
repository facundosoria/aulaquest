package com.utn.tpi.roadmap.clients.courses;

import com.utn.tpi.roadmap.common.web.ApiException;
import org.springframework.http.HttpStatus;

/** Courses no respondió los parámetros efectivos o los devolvió inválidos. */
public class CourseParametersUnavailableException extends ApiException {

    private static final long serialVersionUID = 1L;

    /**
     * Crea el error de indisponibilidad.
     * @param cause fallo de transporte o valor inválido
     */
    public CourseParametersUnavailableException(Throwable cause) {
        super(HttpStatus.SERVICE_UNAVAILABLE, cause, "courses.parameters-unavailable");
    }

    /**
     * Crea el error con un detalle para el log.
     * @param detail qué falló
     */
    public CourseParametersUnavailableException(String detail) {
        super(HttpStatus.SERVICE_UNAVAILABLE, new IllegalStateException(detail),
                "courses.parameters-unavailable");
    }
}
