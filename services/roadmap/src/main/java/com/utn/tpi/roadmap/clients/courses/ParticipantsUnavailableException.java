package com.utn.tpi.roadmap.clients.courses;

import com.utn.tpi.roadmap.common.web.ApiException;
import org.springframework.http.HttpStatus;

/**
 * Courses no respondió el lote de participantes o respondió con error
 * (HU-48, T9). Existe para que una caída externa del fallback pull no se
 * confunda con "el alumno no está matriculado": el consumidor tiene que
 * enterarse y degradar con un error explícito, nunca con {@code not_enrolled}.
 */
public class ParticipantsUnavailableException extends ApiException {

    private static final long serialVersionUID = 1L;

    /**
     * Crea el error de indisponibilidad.
     * @param cause fallo de transporte, token o respuesta de error
     */
    public ParticipantsUnavailableException(Throwable cause) {
        super(HttpStatus.SERVICE_UNAVAILABLE, cause, "courses.participants-unavailable");
    }
}
