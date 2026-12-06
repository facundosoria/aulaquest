package com.utn.tpi.roadmap.dtos;

/**
 * Respuestas del redrive manual de eventos outbox (ADMIN).
 */
public interface OutboxAdminDtos {

    /**
     * Resultado de un redrive.
     *
     * @param redriven cantidad de eventos reseteados de FAILED a PENDING
     */
    record OutboxRetryReport(int redriven) {
    }
}
