package com.utn.tpi.roadmap.clients.courses;

import org.springframework.http.HttpStatus;

/**
 * Falla al obtener el token técnico para validar el curso (T-45.7).
 * Retorna 503 con código propio para distinguirlo de Courses caído.
 */
public class OwnershipTokenUnavailableException extends OwnershipUnavailableException {

    private static final long serialVersionUID = 1L;

    /**
     * Crea el error cuando falla la obtención del token técnico.
     * @param cause fallo de Users o de autenticación técnica
     */
    public OwnershipTokenUnavailableException(Throwable cause) {
        super(HttpStatus.SERVICE_UNAVAILABLE, cause, "courses.ownership-token-unavailable");
    }
}
