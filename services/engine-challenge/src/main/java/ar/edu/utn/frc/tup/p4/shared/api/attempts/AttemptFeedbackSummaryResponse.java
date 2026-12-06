package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.FeedbackState;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.UUID;

/**
 * Summary of an attempt the engine composes for Roadmap (#316): the academic result and up
 * to three findings of the correction that set it.
 *
 * @param attemptId attempt summarized
 * @param challengeId challenge of the attempt
 * @param correctionId correction the findings come from, or null
 * @param feedbackState whether the findings can be shown, and why not
 * @param result academic result owned by the engine, always present
 * @param summaryItems up to three findings; empty unless the state is AVAILABLE
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Resumen del intento compuesto por el Motor: resultado y hasta tres hallazgos (#316)")
public record AttemptFeedbackSummaryResponse(
        @Schema(description = "Intento resumido")
        @JsonProperty("attempt_id")
        UUID attemptId,
        @Schema(description = "Desafio del intento")
        @JsonProperty("challenge_id")
        UUID challengeId,
        @Schema(description = "Correccion de la que salen los hallazgos; null si no hay")
        @JsonProperty("correction_id")
        String correctionId,
        @Schema(description = "Si el feedback se puede mostrar y por que no")
        @JsonProperty("feedback_state")
        FeedbackState feedbackState,
        @Schema(description = "Resultado academico del Motor; siempre presente")
        AttemptResultResponse result,
        @Schema(description = "Hasta tres hallazgos; vacio salvo con feedback_state AVAILABLE")
        @JsonProperty("summary_items")
        List<FeedbackItemResponse> summaryItems) {
}
