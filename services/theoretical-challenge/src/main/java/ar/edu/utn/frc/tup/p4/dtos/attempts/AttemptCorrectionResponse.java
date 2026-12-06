package ar.edu.utn.frc.tup.p4.dtos.attempts;

import ar.edu.utn.frc.tup.p4.dtos.common.SchemaTypes;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * HU68 - Respaldo de {@code CHALLENGE_CORRECTED} para el motor: los mismos tres campos
 * que el evento y que el {@code /correction} del G05.
 *
 * <p>HU54 (contrato G04-Motor v0.4, §5.3): suma, sin cambiar los anteriores, la revision vigente y
 * los datos de su ultima rectificacion, asi el motor recupera un {@code CHALLENGE_GRADE_RECTIFIED}
 * perdido sin otro endpoint. Todo sale de la misma revision confirmada.</p>
 *
 * @param attemptId         el intento
 * @param status            {@code COMPLETED}
 * @param quality           la nota, de 0 a 100 con dos decimales
 * @param gradeRevision     HU54: la revision academica vigente; 1 si nunca se rectifico
 * @param auditId           HU54: el asiento de la ultima rectificacion; {@code null} en la revision 1
 * @param rectifiedAt       HU54: cuando se confirmo; {@code null} en la revision 1
 * @param reason            HU54: el motivo; {@code null} en la revision 1
 * @param performedByUserId HU54: quien la origino; {@code null} en la revision 1
 */
@Schema(description = "Nota del intento (respaldo del evento CHALLENGE_CORRECTED y de CHALLENGE_GRADE_RECTIFIED)")
public record AttemptCorrectionResponse(@JsonProperty("attempt_id") UUID attemptId, String status,
                                        @Schema(description = "Nota de 0 a 100 con 2 decimales, siempre sobre 100 "
                                                + "aunque el cuestionario este en escala 10 (HU71)",
                                                example = "87.55")
                                        BigDecimal quality,
                                        @Schema(description = "HU54: revision academica de la nota. La primera nota "
                                                + "es la 1 y cada rectificacion suma uno", example = "2")
                                        @JsonProperty("grade_revision") int gradeRevision,
                                        @Schema(types = {SchemaTypes.STRING, SchemaTypes.NULL}, format = "uuid",
                                                description = "HU54: asiento de la ultima rectificacion; null en la "
                                                        + "revision 1")
                                        @JsonProperty("audit_id") UUID auditId,
                                        @Schema(types = {SchemaTypes.STRING, SchemaTypes.NULL}, format = "date-time",
                                                description = "HU54: cuando se confirmo la ultima rectificacion, en UTC; "
                                                        + "null en la revision 1")
                                        @JsonProperty("rectified_at") Instant rectifiedAt,
                                        @Schema(types = {SchemaTypes.STRING, SchemaTypes.NULL},
                                                description = "HU54: motivo de la ultima rectificacion; null en la "
                                                        + "revision 1")
                                        String reason,
                                        @Schema(types = {SchemaTypes.STRING, SchemaTypes.NULL},
                                                description = "HU54: quien origino la ultima rectificacion; null en la "
                                                        + "revision 1")
                                        @JsonProperty("performed_by_user_id") String performedByUserId) {
}
