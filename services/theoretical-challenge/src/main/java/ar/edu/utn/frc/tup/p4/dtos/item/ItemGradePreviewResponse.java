package ar.edu.utn.frc.tup.p4.dtos.item;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * D23 - Simulacion de notas sin asentar cambios academicos.
 *
 * @param increased         cuantas entregas suben de nota
 * @param decreased         cuantas entregas bajan de nota
 * @param unchanged         cuantas entregas quedan igual
 * @param passedToFailed    cuantas pasan de aprobado a desaprobado; {@code null} sin umbral del Motor
 * @param failedToPassed    cuantas pasan de desaprobado a aprobado; {@code null} sin umbral del Motor
 * @param incompatibleCount cuantas quedan incompatibles (un puntaje manual supera el maximo nuevo)
 * @param manualTotalCount  O-6: cuantas tienen una nota total fijada a mano; el recalculo no las cambia, queda
 *                          como conflicto para que el profesor elija, y no cuentan en suben ni bajan
 * @param students          la nota anterior y la simulada de cada entrega
 */
@Schema(description = "D23: notas simuladas de entregas afectadas; los cruces son nulos sin umbral del Motor")
public record ItemGradePreviewResponse(
        int increased,
        int decreased,
        int unchanged,
        @JsonProperty("passed_to_failed") @JsonInclude(JsonInclude.Include.ALWAYS) Integer passedToFailed,
        @JsonProperty("failed_to_passed") @JsonInclude(JsonInclude.Include.ALWAYS) Integer failedToPassed,
        @JsonProperty("incompatible_count") int incompatibleCount,
        @JsonProperty("manual_total_count") int manualTotalCount,
        List<StudentGrade> students) {

    /**
     * Una entrega y su nota vigente y simulada; no revela identidad personal.
     *
     * @param deliveryId    la entrega
     * @param previousGrade la nota vigente
     * @param newGrade      la nota simulada, o {@code null} si la combinacion es incompatible; con
     *                      {@code MANUAL_TOTAL} es la nota calculada, que no se asienta sola
     * @param status        el estado de la simulacion
     */
    public record StudentGrade(
            @JsonProperty("delivery_id") UUID deliveryId,
            @JsonProperty("previous_grade") BigDecimal previousGrade,
            @JsonProperty("new_grade") @JsonInclude(JsonInclude.Include.ALWAYS) BigDecimal newGrade,
            String status) {
    }
}
