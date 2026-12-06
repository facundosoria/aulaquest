package ar.edu.utn.frc.tup.p4.shared.api.progress;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeProgressStatus;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.util.UUID;

/**
 * One cell of a course grade matrix: what one student obtained in one challenge.
 *
 * @param challengeId challenge the cell answers for
 * @param countedScore score of the attempt that counts, or null when nothing counts yet
 * @param countedAttemptId attempt that defines the counted score, or null
 * @param verdict academic verdict of the counted attempt, or null when there is none
 * @param status progress status of the challenge, already masked when a result stays private
 * @param attemptsUsed NORMAL attempts consumed
 * @param late whether the counted attempt was delivered after its deadline
 * @param pendingCorrection whether an attempt awaits correction or manual grading
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "One cell of a course grade matrix")
public record CourseGradeMatrixCellResponse(
        @Schema(description = "Challenge the cell answers for")
        @JsonProperty("challenge_id")
        UUID challengeId,

        @Schema(description = "Score of the attempt that counts, or null when nothing counts yet")
        @JsonProperty("counted_score")
        BigDecimal countedScore,

        @Schema(description = "Attempt that defines the counted score, or null")
        @JsonProperty("counted_attempt_id")
        UUID countedAttemptId,

        @Schema(description = "Academic verdict of the counted attempt, or null when there is none")
        AcademicResultStatus verdict,

        @Schema(description = "Progress status of the challenge, masked while a result stays private")
        ChallengeProgressStatus status,

        @Schema(description = "NORMAL attempts consumed")
        @JsonProperty("attempts_used")
        int attemptsUsed,

        @Schema(description = "Whether the counted attempt was delivered after its deadline")
        boolean late,

        @Schema(description = "Whether an attempt awaits correction or manual grading")
        @JsonProperty("pending_correction")
        boolean pendingCorrection) {
}
