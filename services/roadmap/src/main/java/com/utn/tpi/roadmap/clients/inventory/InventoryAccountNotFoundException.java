package com.utn.tpi.roadmap.clients.inventory;

import com.utn.tpi.roadmap.common.web.ApiException;
import org.springframework.http.HttpStatus;

import java.util.UUID;

/**
 * Accounting no reconoce la cuenta del alumno en la cohorte consultada
 * (404 {@code ACCOUNT_NOT_FOUND}). Es un faltante de datos, no una caída del
 * servicio de vidas: se informa como 404 Problem Details con código propio,
 * conservando los IDs consultados para poder crearla por el flujo previsto.
 * Nunca se traduce a {@code no_lives} ni habilita la apertura.
 */
public class InventoryAccountNotFoundException extends ApiException {

    private static final long serialVersionUID = 1L;

    /**
     * Crea el error de cuenta ausente.
     * @param courseCohortId cohorte consultada (el {@code courseId} de Accounting)
     * @param studentId alumno consultado
     * @param cause error HTTP original de Accounting
     */
    public InventoryAccountNotFoundException(UUID courseCohortId, UUID studentId, Throwable cause) {
        super(HttpStatus.NOT_FOUND, cause, "inventory.account-not-found", courseCohortId, studentId);
    }
}
