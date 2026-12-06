package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Retry XP penalty of one attempt, frozen when it opened, so the student can check why XP was removed,
 * which of their attempts caused it and with what rule. With the policy disabled only {@code enabled}
 * is published. On an open attempt the XP amounts are absent: only the stake is known.
 *
 * @param enabled whether the cohort policy applied to the attempt
 * @param policy frozen percentages
 * @param baseXp challenge XP before the penalty
 * @param requestedPercent sum of every component before the maximum
 * @param appliedPercent percentage removed after the maximum
 * @param capped whether the maximum reduced the penalty
 * @param penaltyXp experience removed, zero or negative
 * @param awardedXp challenge XP after the penalty
 * @param failedAttempts counted failures of the series
 * @param recoveries counted recoveries the series required
 */
@SuppressWarnings("PMD.CommentSize")
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(description = "Penalizacion de XP por reintentos")
public record RetryPenaltyResponse(
        @Schema(description = "Si la politica de la cohorte aplico al intento")
        boolean enabled,

        @Schema(description = "Porcentajes congelados al abrir el intento")
        Policy policy,

        @Schema(description = "XP del desafio antes de la penalizacion; ausente con el intento abierto")
        @JsonProperty("base_xp")
        Integer baseXp,

        @Schema(description = "Suma de los componentes antes del tope")
        @JsonProperty("requested_percent")
        Integer requestedPercent,

        @Schema(description = "Porcentaje descontado despues del tope")
        @JsonProperty("applied_percent")
        Integer appliedPercent,

        @Schema(description = "Si el tope redujo la penalizacion")
        Boolean capped,

        @Schema(description = "XP descontada, cero o negativa; ausente con el intento abierto")
        @JsonProperty("penalty_xp")
        Integer penaltyXp,

        @Schema(description = "XP del desafio despues de la penalizacion; ausente con el intento abierto")
        @JsonProperty("awarded_xp")
        Integer awardedXp,

        @Schema(description = "Intentos fallidos contados de la serie")
        @JsonProperty("failed_attempts")
        List<FailedAttempt> failedAttempts,

        @Schema(description = "Recuperaciones contadas que hizo necesarias la serie")
        List<Recovery> recoveries) {

    /** Published block of a disabled policy.
     * @return the disabled block
     */
    public static RetryPenaltyResponse disabled() {
        return new RetryPenaltyResponse(false, null, null, null, null, null, null, null, null, null);
    }

    /**
     * Frozen policy percentages.
     *
     * @param perRetryPercent percent per failed attempt
     * @param perLifeLostPercent percent per confirmed lost life
     * @param perRecoveryPercent percent per recovery
     * @param maxPercent maximum total percent
     */
    public record Policy(
            @JsonProperty("per_retry_percent")
            int perRetryPercent,
            @JsonProperty("per_life_lost_percent")
            int perLifeLostPercent,
            @JsonProperty("per_recovery_percent")
            int perRecoveryPercent,
            @JsonProperty("max_percent")
            int maxPercent) {
    }

    /**
     * One counted failure.
     *
     * @param attemptId failed attempt
     * @param attemptNumber number in the series
     * @param outcome FAILED, ABANDONED or EXPIRED
     * @param closedAt closure time
     * @param lifeLost whether Accounting confirmed the life it cost
     */
    public record FailedAttempt(
            @JsonProperty("attempt_id")
            UUID attemptId,
            @JsonProperty("attempt_number")
            Integer attemptNumber,
            String outcome,
            @JsonProperty("closed_at")
            LocalDateTime closedAt,
            @JsonProperty("life_lost")
            boolean lifeLost) {
    }

    /**
     * One counted recovery.
     *
     * @param attemptId recovery attempt
     * @param challengeId recovery challenge
     * @param completedAt recovery completion time
     * @param depletingAttemptId attempt of this series that left the student at zero lives
     * @param depletedAt time of that debit
     */
    @SuppressWarnings("PMD.CommentSize")
    public record Recovery(
            @JsonProperty("attempt_id")
            UUID attemptId,
            @JsonProperty("challenge_id")
            UUID challengeId,
            @JsonProperty("completed_at")
            LocalDateTime completedAt,
            @JsonProperty("depleting_attempt_id")
            UUID depletingAttemptId,
            @JsonProperty("depleted_at")
            LocalDateTime depletedAt) {
    }
}
