package com.utn.tpi.roadmap.clients.courses;

import com.utn.tpi.roadmap.common.web.ApiException;
import org.springframework.http.HttpStatus;

/**
 * Courses no respondió las comisiones o respondió con error (HT-10, T-10.2).
 * Existe para que una caída externa no se confunda con "sin comisiones":
 * el consumidor tiene que enterarse.
 */
public class GroupsUnavailableException extends ApiException {

    private static final long serialVersionUID = 1L;

    /**
     * Crea el error de indisponibilidad.
     * @param cause fallo de transporte, token o respuesta de error
     */
    public GroupsUnavailableException(Throwable cause) {
        super(HttpStatus.SERVICE_UNAVAILABLE, cause, "courses.groups-unavailable");
    }
}
