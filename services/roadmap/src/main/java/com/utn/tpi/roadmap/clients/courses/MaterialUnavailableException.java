package com.utn.tpi.roadmap.clients.courses;

import com.utn.tpi.roadmap.common.web.ApiException;
import org.springframework.http.HttpStatus;

/**
 * Courses no respondió el material por lote (HU-42, P-11.6).
 * Existe para que una caída externa no se confunda con "sin material":
 * el consumidor tiene que enterarse.
 */
public class MaterialUnavailableException extends ApiException {

    private static final long serialVersionUID = 1L;

    /**
     * Crea el error de indisponibilidad.
     * @param cause fallo de transporte, token o respuesta de error
     */
    public MaterialUnavailableException(Throwable cause) {
        super(HttpStatus.SERVICE_UNAVAILABLE, cause, "courses.material-unavailable");
    }
}
