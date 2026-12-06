package com.utn.tpi.roadmap.clients.inventory;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Vidas, saldo e ítems de un alumno en un curso en una sola lectura
 * (acta v1 §3.7, T-35.1). Solo para mostrar: el Gate nunca decide con
 * este resumen, decide con {@link StudentLives}.
 * @param courseId curso consultado
 * @param studentId alumno consultado
 * @param currentLives vidas actuales
 * @param reservedLives vidas retenidas por intentos abiertos
 * @param availableBalance saldo disponible de monedas
 * @param items listado completo de ítems del alumno en el curso
 * @param retrievedAt instante en que Accounting devolvió estos datos
 */
@SuppressWarnings("PMD.CommentSize")
public record EquipSummary(UUID courseId, UUID studentId, int currentLives, int reservedLives,
                           BigDecimal availableBalance, List<InventoryItem> items, Instant retrievedAt) {

    /**
     * Copia defensiva del listado de ítems.
     * @param courseId curso consultado
     * @param studentId alumno consultado
     * @param currentLives vidas actuales
     * @param reservedLives vidas reservadas
     * @param availableBalance saldo disponible
     * @param items ítems del alumno
     * @param retrievedAt instante de la lectura
     */
    public EquipSummary {
        items = List.copyOf(items);
    }

    /**
     * Vidas vigentes que no están reservadas por un intento abierto.
     * @return vidas libres
     */
    public int freeLives() {
        return currentLives - reservedLives;
    }
}
