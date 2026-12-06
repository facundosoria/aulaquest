package ar.edu.utn.frc.tup.p4.shared.api.progress;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeProgressStatus;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.util.UUID;

/**
 * Progreso del alumno en un desafío (G09-HU10, G09-HU41).
 *
 * @param challengeId identificador del desafío
 * @param title título del desafío
 * @param status estado de avance en el desafío
 * @param attemptsUsed cantidad de intentos consumidos
 * @param attemptsLeft cantidad de intentos disponibles restantes
 * @param bestScore mejor calificación obtenida
 * @param countedScore calificación del intento que cuenta según la regla configurada
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Resumen de progreso del alumno en un desafio")
public record StudentChallengeProgressResponse(
        @Schema(description = "Identificador unico del desafio")
        @JsonProperty("challenge_id")
        UUID challengeId,
        @Schema(description = "Titulo del desafio")
        String title,
        @Schema(description = "Estado de avance en el desafio")
        ChallengeProgressStatus status,
        @Schema(description = "Cantidad de intentos consumidos")
        @JsonProperty("attempts_used")
        Integer attemptsUsed,
        @Schema(description = "Cantidad de intentos disponibles restantes")
        @JsonProperty("attempts_left")
        Integer attemptsLeft,
        @Schema(description = "Mejor calificacion obtenida")
        @JsonProperty("best_score")
        BigDecimal bestScore,
        @Schema(description = "Calificacion del intento que cuenta segun la regla configurada (G09-HU41)")
        @JsonProperty("counted_score")
        BigDecimal countedScore
) {
    /**
     * Backward-compatible constructor when countedScore equals bestScore.
     *
     * @param pChallengeId challenge identifier
     * @param pTitle challenge title
     * @param pStatus challenge progress status
     * @param pAttemptsUsed number of attempts used
     * @param pAttemptsLeft number of attempts left
     * @param pBestScore best score obtained
     */
    public StudentChallengeProgressResponse(
            UUID pChallengeId,
            String pTitle,
            ChallengeProgressStatus pStatus,
            Integer pAttemptsUsed,
            Integer pAttemptsLeft,
            BigDecimal pBestScore) {
        this(pChallengeId, pTitle, pStatus, pAttemptsUsed, pAttemptsLeft, pBestScore, pBestScore);
    }
}
