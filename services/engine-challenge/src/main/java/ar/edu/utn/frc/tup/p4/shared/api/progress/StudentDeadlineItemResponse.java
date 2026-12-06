package ar.edu.utn.frc.tup.p4.shared.api.progress;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeProgressStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

/**
 * Represents a challenge deadline and the student's progress for the schedule timeline.
 *
 * @param challengeId unique challenge identifier
 * @param courseId course or cohort identifier, if known
 * @param title title of the academic version
 * @param contentType challenge type (THEORETICAL or PRACTICAL)
 * @param dueAt deadline timestamp in UTC
 * @param status student progress status
 * @param attemptsLeft number of remaining normal attempts
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Challenge deadline and student progress for the schedule view")
public record StudentDeadlineItemResponse(
        @Schema(description = "Challenge identifier")
        @JsonProperty("challenge_id")
        UUID challengeId,

        @Schema(description = "Course or cohort identifier, when known")
        @JsonProperty("course_id")
        UUID courseId,

        @Schema(description = "Title of the challenge version")
        String title,

        @Schema(description = "Challenge type: THEORETICAL or PRACTICAL")
        @JsonProperty("content_type")
        ChallengeType contentType,

        @Schema(description = "Deadline timestamp in UTC")
        @JsonProperty("due_at")
        Instant dueAt,

        @Schema(description = "Student progress status on the challenge")
        ChallengeProgressStatus status,

        @Schema(description = "Number of remaining normal attempts available")
        @JsonProperty("attempts_left")
        int attemptsLeft) {
}
