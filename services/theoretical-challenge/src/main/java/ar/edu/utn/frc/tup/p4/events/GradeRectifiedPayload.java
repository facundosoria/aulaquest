package ar.edu.utn.frc.tup.p4.events;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * HU54 - Payload de {@code CHALLENGE_GRADE_RECTIFIED}: el cambio de una nota que el motor ya tenia
 * (contrato G04-Motor v0.4, §5.2).
 *
 * <p>No reemplaza a {@code CHALLENGE_CORRECTED}: ese sigue siendo la primera nota, revision 1. La
 * nota va de 0 a 100 con dos decimales, igual que ahi (CI-69), sea cual sea la escala del
 * cuestionario (HU71). Todos los campos son obligatorios.</p>
 *
 * @param attemptId        el intento del motor
 * @param gradeRevision    la revision academica nueva, desde 2
 * @param previousQuality  la nota de la revision anterior
 * @param quality          la nota nueva
 * @param auditId          el asiento de la rectificacion en G04
 * @param reason           el motivo
 * @param performedByUserId quien origino el cambio
 * @param rectifiedAt      cuando se confirmo, en UTC
 */
public record GradeRectifiedPayload(@JsonProperty("attempt_id") String attemptId,
                                    @JsonProperty("grade_revision") int gradeRevision,
                                    @JsonProperty("previous_quality") BigDecimal previousQuality,
                                    BigDecimal quality,
                                    @JsonProperty("audit_id") String auditId,
                                    String reason,
                                    @JsonProperty("performed_by_user_id") String performedByUserId,
                                    @JsonProperty("rectified_at") Instant rectifiedAt) {
}
