package com.utn.tpi.roadmap.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.tpi.roadmap.clients.inventory.EquipSummary;
import com.utn.tpi.roadmap.clients.inventory.InventoryItem;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Pantalla de inventario del alumno (HU-35, T-35.1): proxy de lo que
 * informa Accounting, con aviso explícito cuando el dato es el último
 * conocido y no el vigente (acta v1 §6.2).
 */
@SuppressWarnings("PMD.CommentSize")
public interface InventoryDtos {

    /**
     * @param courseCohortId cohorte (Courses; en JSON es {@code course_id})
     * @param studentId alumno autenticado
     * @param currentLives vidas actuales
     * @param reservedLives vidas retenidas por intentos abiertos
     * @param freeLives vidas que puede poner en juego
     * @param availableBalance saldo disponible de monedas
     * @param items ítems del alumno con efecto, estado y condición de uso
     * @param stale {@code true} si Accounting no respondió y se muestra el último dato conocido
     * @param retrievedAt instante en que Accounting devolvió estos datos
     * @param notice aviso de desactualización; {@code null} si el dato es vigente
     */
    record InventoryView(@JsonProperty("course_id") UUID courseCohortId,
                         @JsonProperty("student_id") UUID studentId,
                         @JsonProperty("current_lives") int currentLives,
                         @JsonProperty("reserved_lives") int reservedLives,
                         @JsonProperty("free_lives") int freeLives,
                         @JsonProperty("available_balance") BigDecimal availableBalance,
                         List<InventoryItemView> items, boolean stale,
                         @JsonProperty("retrieved_at") Instant retrievedAt, String notice) {

        /**
         * Arma la vista desde el resumen de Accounting.
         * @param summary resumen vigente o último conocido
         * @param notice aviso de desactualización, {@code null} si es vigente
         * @return la vista
         */
        public static InventoryView from(EquipSummary summary, String notice) {
            List<InventoryItemView> items = summary.items().stream().map(InventoryItemView::from).toList();
            return new InventoryView(summary.courseId(), summary.studentId(), summary.currentLives(),
                    summary.reservedLives(), summary.freeLives(), summary.availableBalance(), items,
                    notice != null, summary.retrievedAt(), notice);
        }
    }

    /**
     * @param itemInstanceId instancia del ítem (la que se equipa en T-35.2)
     * @param catalogItemId ítem de catálogo
     * @param itemName nombre visible
     * @param itemType tipo
     * @param itemEffect efecto que aplica el Motor
     * @param applicableChallengeScope condición: a qué desafíos aplica
     * @param status estado de inventario
     * @param maxCharges cargas totales; {@code null} en un ítem por tiempo
     * @param remainingUses usos restantes; {@code null} en un ítem por tiempo
     * @param expiresAt vencimiento de un ítem por tiempo; {@code null} en uno por cargas
     * @param durationMinutes duración de un ítem por tiempo; {@code null} en uno por cargas
     */
    // "null" se repite a propósito: es el tipo nulable de OpenAPI 3.1 en cada campo.
    @SuppressWarnings("PMD.AvoidDuplicateLiterals")
    record InventoryItemView(@JsonProperty("item_instance_id") UUID itemInstanceId,
                             @JsonProperty("catalog_item_id") String catalogItemId,
                             @JsonProperty("item_name") String itemName,
                             @JsonProperty("item_type") String itemType,
                             @JsonProperty("item_effect") String itemEffect,
                             @JsonProperty("applicable_challenge_scope") String applicableChallengeScope,
                             String status,
                             @Schema(types = {"integer", "null"}, format = "int32")
                             @JsonProperty("max_charges") Integer maxCharges,
                             @Schema(types = {"integer", "null"}, format = "int32")
                             @JsonProperty("remaining_uses") Integer remainingUses,
                             @Schema(types = {"string", "null"}, format = "date-time")
                             @JsonProperty("expires_at") Instant expiresAt,
                             @Schema(types = {"integer", "null"}, format = "int32")
                             @JsonProperty("duration_minutes") Integer durationMinutes) {

        /**
         * @param item ítem informado por Accounting
         * @return la vista del ítem
         */
        public static InventoryItemView from(InventoryItem item) {
            return new InventoryItemView(item.itemInstanceId(), item.catalogItemId(), item.itemName(),
                    item.itemType(), item.itemEffect(), item.applicableChallengeScope(), item.status(),
                    item.maxCharges(), item.remainingUses(), item.expiresAt(), item.durationMinutes());
        }
    }
}
