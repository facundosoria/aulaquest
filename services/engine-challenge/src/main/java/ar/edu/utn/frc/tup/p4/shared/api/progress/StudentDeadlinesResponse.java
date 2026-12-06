package ar.edu.utn.frc.tup.p4.shared.api.progress;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;

/**
 * List of challenge deadlines for the student's schedule timeline.
 *
 * @param content list of challenges with deadlines
 * @param generatedAt response generation instant in UTC
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Challenge deadlines for the student schedule timeline")
public record StudentDeadlinesResponse(
        @Schema(description = "Challenges with deadlines")
        List<StudentDeadlineItemResponse> content,

        @Schema(description = "Response generation timestamp in UTC")
        @JsonProperty("generated_at")
        Instant generatedAt) {
}
