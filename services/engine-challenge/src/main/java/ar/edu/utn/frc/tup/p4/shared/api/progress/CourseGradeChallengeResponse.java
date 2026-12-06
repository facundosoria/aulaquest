package ar.edu.utn.frc.tup.p4.shared.api.progress;

import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptDetailResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeProgressStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * One challenge of a student's grade breakdown: what counted, what it counted for and why.
 *
 * @param challengeId challenge of the course
 * @param title title of the current academic version, or null when the challenge has none
 * @param contentType theoretical or practical challenge
 * @param mandatory whether the course marks it as mandatory, or null when the caller did not report it
 * @param weight relative weight used by the rule; today always 1
 * @param approvalThreshold threshold of the current academic version, or null when it has none
 * @param bestScore highest nominal score among the attempts closed with a verdict, or null
 * @param countedScore score of the attempt that counts, or null when nothing counts yet
 * @param countedAttemptId attempt that defines the counted score, or null
 * @param verdict academic verdict of the counted attempt, or null when there is none
 * @param xp experience the counted attempt awarded, or null when nothing counts yet
 * @param coins coins the counted attempt awarded, or null when nothing counts yet
 * @param status progress status of the challenge, already masked when a result stays private
 * @param attemptsUsed NORMAL attempts consumed
 * @param attemptsLeft NORMAL attempts still available
 * @param pendingCorrection whether an attempt awaits correction or manual grading
 * @param late whether the counted attempt was delivered after its deadline
 * @param attempts every attempt of the student at the challenge, ordered by attempt number
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "One challenge of a student's grade breakdown")
public record CourseGradeChallengeResponse(
        @Schema(description = "Challenge of the course")
        @JsonProperty("challenge_id")
        UUID challengeId,

        @Schema(description = "Title of the current academic version, or null when the challenge has none")
        String title,

        @Schema(description = "Theoretical or practical challenge")
        @JsonProperty("content_type")
        ChallengeType contentType,

        @Schema(description = "Whether the course marks it as mandatory, or null when unreported")
        Boolean mandatory,

        @Schema(description = "Relative weight used by the rule; today always 1")
        BigDecimal weight,

        @Schema(description = "Threshold of the current academic version, or null when it has none")
        @JsonProperty("approval_threshold")
        Integer approvalThreshold,

        @Schema(description = "Highest nominal score among the attempts closed with a verdict, or null")
        @JsonProperty("best_score")
        BigDecimal bestScore,

        @Schema(description = "Score of the attempt that counts, or null when nothing counts yet")
        @JsonProperty("counted_score")
        BigDecimal countedScore,

        @Schema(description = "Attempt that defines the counted score, or null")
        @JsonProperty("counted_attempt_id")
        UUID countedAttemptId,

        @Schema(description = "Academic verdict of the counted attempt, or null when there is none")
        AcademicResultStatus verdict,

        @Schema(description = "Experience the counted attempt awarded, or null when nothing counts yet")
        Integer xp,

        @Schema(description = "Coins the counted attempt awarded, or null when nothing counts yet")
        BigDecimal coins,

        @Schema(description = "Progress status of the challenge, masked while a result stays private")
        ChallengeProgressStatus status,

        @Schema(description = "NORMAL attempts consumed")
        @JsonProperty("attempts_used")
        int attemptsUsed,

        @Schema(description = "NORMAL attempts still available")
        @JsonProperty("attempts_left")
        int attemptsLeft,

        @Schema(description = "Whether an attempt awaits correction or manual grading")
        @JsonProperty("pending_correction")
        boolean pendingCorrection,

        @Schema(description = "Whether the counted attempt was delivered after its deadline")
        boolean late,

        @Schema(description = "Every attempt of the student at the challenge, ordered by attempt number")
        List<AttemptDetailResponse> attempts) {
}
