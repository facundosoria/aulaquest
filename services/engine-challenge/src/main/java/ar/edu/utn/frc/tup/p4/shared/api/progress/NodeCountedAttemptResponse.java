package ar.edu.utn.frc.tup.p4.shared.api.progress;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CountedAttempt;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.NodeAttemptState;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Attempt that represents a roadmap node for one student (#316).
 *
 * @param studentId student whose node is read
 * @param courseId course cohort of the node
 * @param nodeId roadmap node
 * @param challengeId challenge the node shows
 * @param state why there is, or is not, a counted attempt
 * @param countedAttemptId attempt that counts, or null when the state is not COUNTED
 * @param countedScore score of the counted attempt, or null
 * @param verdict academic verdict of the counted attempt, or null
 * @param countedAttemptRule rule the challenge applies to pick the counted attempt
 * @param attemptsUsed activated NORMAL and LLM attempts used in the course
 * @param attemptsLeft NORMAL attempts still available in the course
 * @param maxScore top of the scale the counted score is on (the challenge max_score, 100 by default)
 * @param resultsVisibleAt when the student will be able to see the score; only with RESULTS_HIDDEN, null otherwise
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Intento que representa un nodo del roadmap para un alumno (#316)")
public record NodeCountedAttemptResponse(
        @Schema(description = "Alumno consultado")
        @JsonProperty("student_id")
        UUID studentId,
        @Schema(description = "Curso o cohorte del nodo")
        @JsonProperty("course_id")
        UUID courseId,
        @Schema(description = "Nodo del roadmap")
        @JsonProperty("node_id")
        UUID nodeId,
        @Schema(description = "Desafio que muestra el nodo")
        @JsonProperty("challenge_id")
        UUID challengeId,
        @Schema(description = "Estado del nodo respecto al intento que cuenta (COUNTED, IN_PROGRESS, "
                + "PENDING_CORRECTION, RESULTS_HIDDEN, NO_RESULT, NO_ATTEMPTS o NO_HISTORICAL_REFERENCE)")
        NodeAttemptState state,
        @Schema(description = "Intento que cuenta segun la regla del desafio; null si state no es COUNTED")
        @JsonProperty("counted_attempt_id")
        UUID countedAttemptId,
        @Schema(description = "Nota del intento que cuenta; null si no hay intento que cuenta")
        @JsonProperty("counted_score")
        BigDecimal countedScore,
        @Schema(description = "Veredicto academico del intento que cuenta; null si no hay")
        AcademicResultStatus verdict,
        @Schema(description = "Regla del desafio para elegir el intento que cuenta (BEST, LAST o FIRST_PASSED)")
        @JsonProperty("counted_attempt_rule")
        CountedAttempt countedAttemptRule,
        @Schema(description = "Intentos NORMAL y LLM activados usados en el desafio dentro del curso")
        @JsonProperty("attempts_used")
        int attemptsUsed,
        @Schema(description = "Intentos NORMAL que le quedan en el curso; LLM no consume el presupuesto NORMAL")
        @JsonProperty("attempts_left")
        int attemptsLeft,
        @Schema(description = "Maximo de la escala de la nota: el max_score del desafio con que se corrigio el "
                + "intento que cuenta (o el de la version actual si no hay); 100 por defecto")
        @JsonProperty("max_score")
        int maxScore,
        @Schema(description = "Cuando el alumno podra ver la nota; solo con state RESULTS_HIDDEN, null en otro caso")
        @JsonProperty("results_visible_at")
        Instant resultsVisibleAt
) {
}
