package com.utn.tpi.roadmap.clients.courses;

import com.utn.tpi.roadmap.common.web.ApiException;
import org.springframework.http.HttpStatus;

/**
 * Courses no respondió o respondió con error.
 * Existe para que un fallo externo no se confunda con un catálogo
 * vacío: el consumidor tiene que enterarse (HT-03, T-03.4).
 */
public class CatalogUnavailableException extends ApiException {

    private static final long serialVersionUID = 1L;

    /**
     * Crea el error de indisponibilidad.
     * @param cause fallo de transporte o respuesta de error
     */
    public CatalogUnavailableException(Throwable cause) {
        super(HttpStatus.SERVICE_UNAVAILABLE, cause, "courses.catalog-unavailable");
    }
}
