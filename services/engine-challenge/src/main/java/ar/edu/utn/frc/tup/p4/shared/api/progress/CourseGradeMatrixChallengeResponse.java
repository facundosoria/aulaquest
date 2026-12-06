package ar.edu.utn.frc.tup.p4.shared.api.progress;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.util.UUID;

/**
 * Column of a course grade matrix: the challenge every row answers for.
 *
 * @param challengeId challenge of the course
 * @param title title of the current academic version, or null when the challenge has none
 * @param contentType theoretical or practical challenge
 * @param mandatory whether the course marks it as mandatory, or null when the caller did not report it
 * @param weight relative weight used by the rule; today always 1
 * @param approvalThreshold threshold of the current academic version, or null when it has none
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Column of a course grade matrix")
public record CourseGradeMatrixChallengeResponse(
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
        Integer approvalThreshold) {
}
