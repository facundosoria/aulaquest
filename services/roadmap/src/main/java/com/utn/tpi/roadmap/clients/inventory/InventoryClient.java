package com.utn.tpi.roadmap.clients.inventory;

import java.util.UUID;

/**
 * Puerto de disponibilidad de vidas en Accounting (HT-03, T-03.2).
 * El dominio no conoce HTTP, Gateway ni el DTO externo. Roadmap solo
 * lee; Accounting acredita, descuenta y aplica el techo. Un 4xx no es
 * indisponibilidad: las lecturas lanzan InventoryAccountNotFoundException
 * (cuenta ausente) o InventoryRequestRejectedException (consulta rechazada).
 */
public interface InventoryClient {

    /**
     * Trae las vidas actuales y reservadas de un alumno en un curso.
     * Las lee del endpoint liviano §3.1 (no depende del flag de inventario).
     * @param courseId curso consultado
     * @param studentId alumno consultado
     * @return disponibilidad vigente de vidas
     * @throws InventoryUnavailableException si Accounting no responde
     */
    StudentLives fetchLives(UUID courseId, UUID studentId);

    /**
     * Trae vidas, saldo e ítems de un alumno en un curso (acta v1 §3.7).
     * Alimenta la pantalla de inventario; el Gate no usa este objeto.
     * @param courseId curso consultado
     * @param studentId alumno consultado
     * @return resumen vigente del inventario
     * @throws InventoryUnavailableException si Accounting no responde
     */
    EquipSummary fetchEquipSummary(UUID courseId, UUID studentId);

    /**
     * Descarta la disponibilidad de vidas cacheada, para que la próxima
     * {@link #fetchLives} la relea en vez de servir una entrada previa al cambio.
     * @param courseId curso consultado
     * @param studentId alumno consultado
     */
    void invalidateLives(UUID courseId, UUID studentId);
}
