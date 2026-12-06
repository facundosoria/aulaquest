package com.utn.tpi.roadmap.events;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;

import java.util.UUID;

/** Payload mínimo vigente de una rectificación de resultado del Motor.
 * @param userId estudiante
 * @param courseId cohorte del curso
 * @param attemptId intento rectificado
 * @param challengeId desafío
 * @param resultRevision revisión nueva
 * @param status estado actual
 * @param score nota actual
 * @param targetExperience XP total vigente
 * @param requiredMinimumsMet mínimos comprobados; nullable para compatibilidad
 * @param maxScore escala, si el emisor la incluye
 * @param closureEventId referencia al cierre original
 * @param previousResultRevision revisión que reemplaza
 * @param sourceRevision revisión informativa de la autoridad de origen
 * @param minimumsWaived el profesor dispensó los mínimos obligatorios en esta revisión; nullable
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@SuppressWarnings("PMD.CommentSize")
public record ChallengeResultRectifiedPayload(
        @JsonProperty("id_user") UUID userId,
        @JsonProperty("id_course") UUID courseId,
        @JsonProperty("id_attempt") UUID attemptId,
        @JsonProperty("challenge_id") UUID challengeId,
        @JsonProperty("result_revision") Integer resultRevision,
        @JsonProperty("status") String status,
        @JsonProperty("score") Integer score,
        @JsonProperty("target_experience") Long targetExperience,
        @JsonProperty("required_minimums_met")
        @JsonDeserialize(using = StrictBooleanDeserializer.class) Boolean requiredMinimumsMet,
        @JsonProperty("max_score") Integer maxScore,
        @JsonProperty("closure_event_id") UUID closureEventId,
        @JsonProperty("previous_result_revision") Integer previousResultRevision,
        @JsonProperty("source_revision") Integer sourceRevision,
        @JsonProperty("minimums_waived")
        @JsonDeserialize(using = StrictBooleanDeserializer.class) Boolean minimumsWaived) {

    /**
     * Indica si esta revisión dispensa los mínimos obligatorios; la ausencia equivale a no dispensar.
     * @return true si el profesor dispensó los mínimos en esta revisión
     */
    public boolean waivesMinimums() {
        return Boolean.TRUE.equals(minimumsWaived);
    }

    /**
     * Indica si todos los datos y rangos obligatorios son válidos.
     * {@code targetExperience} se acota al mismo rango que el XP de un cierre
     * porque alimenta el ledger y puede ajustar {@code total_xp}.
     * @return true si el payload es utilizable
     */
    public boolean isComplete() {
        return userId != null && courseId != null && attemptId != null && challengeId != null
                && resultRevision != null && resultRevision >= 2
                && ("APPROVED".equals(status) || "DISAPPROVE".equals(status))
                && score != null && score >= 0
                && (maxScore == null || maxScore > 0 && score <= maxScore)
                && (previousResultRevision == null
                    || previousResultRevision >= 1 && previousResultRevision < resultRevision)
                && XpEventLimits.isValid(targetExperience);
    }
}
