package ar.edu.utn.frc.tup.p4.dtos.corrections;

import ar.edu.utn.frc.tup.p4.models.RectificationOrigin;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * HU54/HU34 - Un cambio de la nota del desafio, como lo ve el profesor (contrato G04-Motor v0.4, §5.3).
 *
 * <p>Es la nota de la entrega entera, no la de una pregunta: el cambio de cada pregunta esta en
 * {@link CorrectionHistoryResponse}. No identifica al alumno ni al intento (HU56, CI-75).</p>
 *
 * @param auditId       el asiento, el mismo {@code audit_id} que recibe el motor
 * @param gradeRevision la revision que creo, desde 2
 * @param previousGrade la nota anterior, de 0 a 100
 * @param newGrade      la nota nueva, de 0 a 100
 * @param origin        que lo origino
 * @param reason        el motivo
 * @param actorId       quien lo origino
 * @param rectifiedAt   cuando se confirmo, en UTC
 */
@Schema(description = "Rectificacion de la nota del desafio (HU54)")
public record GradeRectificationResponse(
        @Schema(description = "Asiento de la rectificacion; es el audit_id que recibe el motor")
        @JsonProperty("audit_id") UUID auditId,
        @Schema(description = "Revision academica que creo; la primera nota es la 1", example = "2")
        @JsonProperty("grade_revision") int gradeRevision,
        @Schema(description = "Nota anterior, de 0 a 100 con 2 decimales", example = "60.00")
        @JsonProperty("previous_grade") BigDecimal previousGrade,
        @Schema(description = "Nota nueva, de 0 a 100 con 2 decimales", example = "80.50")
        @JsonProperty("new_grade") BigDecimal newGrade,
        @Schema(description = "RECALCULATION: cambio de criterio (HU53). MANUAL_UPDATE: un profesor modifico una "
                + "pregunta abierta", example = "MANUAL_UPDATE")
        RectificationOrigin origin,
        @Schema(description = "Motivo del cambio", example = "Se contemplo el desarrollo del punto 3")
        String reason,
        @Schema(description = "Quien origino el cambio", example = "42")
        @JsonProperty("actor_id") String actorId,
        @Schema(description = "Cuando se confirmo, en UTC")
        @JsonProperty("rectified_at") Instant rectifiedAt) {
}
