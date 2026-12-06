package com.utn.tpi.roadmap.clients.inventory;

import java.time.Instant;
import java.util.UUID;

/**
 * Ítem del inventario de un alumno tal como lo informa Accounting en
 * {@code equip-summary} (acta v1 §3.7). Tipo, efecto, alcance y estado
 * viajan como texto: el vocabulario es de Accounting y Roadmap no lo
 * cierra, así un valor nuevo no rompe la lectura (T-35.1).
 * Un ítem es por cargas o por tiempo (tpi-roadmap#432): uno por tiempo
 * trae las cargas en {@code null} y un vencimiento en su lugar.
 * @param itemInstanceId instancia concreta del ítem del alumno
 * @param catalogItemId ítem de catálogo del que proviene
 * @param itemName nombre visible
 * @param itemType tipo (ej. {@code SHIELD}, {@code BOOST})
 * @param itemEffect efecto (ej. {@code LIFE_PROTECTION}, {@code SCORE_MULTIPLIER})
 * @param applicableChallengeScope condición de uso (ej. {@code ALL}, {@code PRACTICAL_ONLY})
 * @param status estado de inventario (ej. {@code EQUIPPED}, {@code CONSUMED})
 * @param maxCharges cargas totales; {@code null} en un ítem por tiempo
 * @param remainingUses usos que le quedan; {@code null} en un ítem por tiempo
 * @param expiresAt vencimiento de un ítem por tiempo; {@code null} en uno por cargas
 * @param durationMinutes duración de un ítem por tiempo; {@code null} en uno por cargas
 */
@SuppressWarnings("PMD.CommentSize")
public record InventoryItem(UUID itemInstanceId, String catalogItemId, String itemName, String itemType,
                            String itemEffect, String applicableChallengeScope, String status,
                            Integer maxCharges, Integer remainingUses,
                            Instant expiresAt, Integer durationMinutes) {
}
