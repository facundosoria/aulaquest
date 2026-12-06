package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptProvisioningPhase;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Detalle de un intento para el historial (G09-HU10, G09-HU41).
 *
 * @param attemptId identificador del intento
 * @param attemptNumber número secuencial del intento
 * @param category origen del intento (NORMAL, RECOVERY o LLM)
 * @param status estado del intento
 * @param startedAt fecha y hora de inicio
 * @param completedAt fecha y hora de finalización
 * @param submittedAt fecha y hora real de entrega
 * @param durationMinutes tiempo empleado en minutos
 * @param resolutionDurationSeconds tiempo de resolución medido por el servidor, o null si aún no se entregó
 * @param score nota original obtenida, o null si está pendiente o vencido
 * @param effectiveScore nota que cuenta, igual a la nota original, o null si no aplica
 * @param verdict veredicto académico, o null si venció
 * @param evaluatedAt instante en que el corrector evaluó el intento, o null si aún no hay resultado
 * @param late true cuando la entrega superó la fecha límite (G09-HU33)
 * @param closureReason motivo de cierre excepcional, o null si cerró normal
 * @param accountingRejection Accounting liquidation rejection, or null when no rejection was recorded
 * @param accountingSettlement Accounting liquidation confirmation, or null when no confirmation arrived
 * @param attemptReversal staff-requested reversal of the settled attempt, or null when not reversed
 * @param workspacePreparationError latest stable practical workspace provisioning error code, or null
 * @param workspacePreparationFailedAt when the latest practical workspace provisioning attempt failed, or null
 * @param rectification revision the current result comes from, or null when never rectified or hidden
 * @param provisioningPhase truthful pending or technical-cancellation phase, or null when not applicable
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Detalle de un intento en el historial del desafio")
public record AttemptDetailResponse(
        @Schema(description = "Identificador del intento")
        @JsonProperty("attempt_id")
        UUID attemptId,
        @Schema(description = "Numero secuencial del intento")
        @JsonProperty("attempt_number")
        Integer attemptNumber,
        @Schema(description = "Origen del intento (NORMAL, RECOVERY o LLM)")
        ChallengeCategory category,
        @Schema(description = "Estado del intento")
        AttemptStatus status,
        @Schema(description = "Fecha y hora de inicio")
        @JsonProperty("started_at")
        LocalDateTime startedAt,
        @Schema(description = "Fecha y hora de finalizacion")
        @JsonProperty("completed_at")
        LocalDateTime completedAt,
        @Schema(description = "Fecha y hora de entrega")
        @JsonProperty("submitted_at")
        LocalDateTime submittedAt,
        @Schema(description = "Tiempo empleado en minutos")
        @JsonProperty("duration_minutes")
        Long durationMinutes,
        @Schema(description = "Tiempo de resolucion medido por el servidor, o null si aun no se entrego")
        @JsonProperty("resolution_duration_seconds")
        Long resolutionDurationSeconds,
        @Schema(description = "Nota original obtenida, o null si esta pendiente o vencido")
        BigDecimal score,
        @Schema(description = "Nota que cuenta, igual a la nota original, o null si no aplica. "
                + "Deprecado: usar counted_score (#316)", deprecated = true)
        @JsonProperty("effective_score")
        BigDecimal effectiveScore,
        @Schema(description = "Veredicto academico (PASSED, FAILED, PENDING, o null si vencio)")
        AcademicResultStatus verdict,
        @Schema(description = "Instante en que el corrector evaluo el intento, o null si aun no hay resultado")
        @JsonProperty("evaluated_at")
        LocalDateTime evaluatedAt,
        @Schema(description = "Entrega fuera de termino")
        Boolean late,
        @Schema(description = "Motivo de cierre excepcional (ej. TIMEOUT), o null si cerro normalmente")
        @JsonProperty("closure_reason")
        String closureReason,

        @Schema(description = "Accounting liquidation rejection, or null when no rejection was recorded. "
                + "A rejection proves Accounting rejected the closure; "
                + "absence of a rejection does not confirm settlement.")
        @JsonProperty("accounting_rejection")
        AttemptLiquidationRejectionResponse accountingRejection,

        @Schema(description = "Accounting liquidation confirmation, or null when no confirmation was recorded. "
                + "A confirmation proves Accounting applied the closure; "
                + "a null means no positive confirmation was recorded: the closure may still be pending, "
                + "it may have been rejected, or it may predate confirmations.")
        @JsonProperty("accounting_settlement")
        AttemptLiquidationConfirmationResponse accountingSettlement,

        @Schema(description = "Reversal of the settled attempt requested by staff, or null when the "
                + "attempt was never reversed. Its status is PENDING until Accounting answers the "
                + "CHALLENGE_REVERSED event, and REJECTED carries the Accounting reason code.")
        @JsonProperty("attempt_reversal")
        AttemptReversalDetailResponse attemptReversal,

        @Schema(description = "Latest stable practical workspace provisioning error code; omitted when null")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        @JsonProperty("workspace_preparation_error")
        String workspacePreparationError,

        @Schema(description = "When the latest practical workspace provisioning attempt failed; omitted when null")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        @JsonProperty("workspace_preparation_failed_at")
        LocalDateTime workspacePreparationFailedAt,

        @Schema(description = "Revision the current result comes from; null when the result was never "
                + "rectified or while it is hidden")
        AttemptRectificationSummaryResponse rectification,

        @Schema(description = "Truthful pending or technical-cancellation phase; null when not applicable")
        @JsonProperty("provisioning_phase")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        AttemptProvisioningPhase provisioningPhase
) {
    /**
     * Score that counts, under the single name progress and the attempt result use (#316).
     *
     * @return the same value as {@code effective_score}
     */
    @JsonProperty("counted_score")
    @Schema(description = "Nota que cuenta; mismo valor que score y effective_score, "
            + "con el nombre unico que usan el progreso y la consulta del intento (#316)")
    public BigDecimal countedScore() {
        return effectiveScore;
    }
}
