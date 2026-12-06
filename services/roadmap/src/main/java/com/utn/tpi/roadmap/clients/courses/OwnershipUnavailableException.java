package com.utn.tpi.roadmap.clients.courses;

import com.utn.tpi.roadmap.common.web.ApiException;
import org.springframework.http.HttpStatus;

/**
 * Courses no respondió al validar el dueño de la cohorte.
 * El editor falla cerrado (403/503), nunca escribe sin dueño (T-01.4).
 */
public class OwnershipUnavailableException extends ApiException {

    private static final long serialVersionUID = 1L;

    /**
     * Crea el error de indisponibilidad.
     * @param cause fallo de transporte o respuesta de error
     */
    public OwnershipUnavailableException(Throwable cause) {
        this(HttpStatus.SERVICE_UNAVAILABLE, cause, "courses.ownership-unavailable");
    }

    /**
     * Crea el error de indisponibilidad con código específico.
     * @param status código HTTP
     * @param cause causa original
     * @param code clave del mensaje sin el prefijo error.
     */
    protected OwnershipUnavailableException(HttpStatus status, Throwable cause, String code) {
        super(status, cause, code);
    }
}
