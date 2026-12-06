package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.FeedbackState;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/**
 * Review of an attempt the engine composes (#316): the academic result and the technical
 * detail of the same correction that set it.
 *
 * @param attemptId attempt reviewed
 * @param challengeId challenge of the attempt
 * @param correctionId correction the detail comes from, or null
 * @param feedbackState whether the detail can be shown, and why not
 * @param result academic result owned by the engine, always present
 * @param correction technical detail, or null unless the state is AVAILABLE
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Revision del intento compuesta por el Motor: resultado y detalle tecnico (#316)")
public record AttemptReviewResponse(
        @Schema(description = "Intento revisado")
        @JsonProperty("attempt_id")
        UUID attemptId,
        @Schema(description = "Desafio del intento")
        @JsonProperty("challenge_id")
        UUID challengeId,
        @Schema(description = "Correccion de la que sale el detalle; null si no hay")
        @JsonProperty("correction_id")
        String correctionId,
        @Schema(description = "Si el detalle se puede mostrar y por que no")
        @JsonProperty("feedback_state")
        FeedbackState feedbackState,
        @Schema(description = "Resultado academico del Motor; siempre presente")
        AttemptResultResponse result,
        @Schema(description = "Detalle tecnico; null salvo con feedback_state AVAILABLE")
        PracticalReviewDetailResponse correction) {
}
