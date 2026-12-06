package ar.edu.utn.frc.tup.p4.shared.api.progress;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Paged attempt history and course summary of the authenticated student.
 *
 * @param data challenges belonging to the requested page with full attempt details
 * @param pagination pagination metadata for the query
 * @param summary course-wide grade, progress and reward totals
 * @param focus resolution of deep link focus target when challenge_id was queried
 * @param success operation success flag, always true
 * @param timestamp instant the response was produced
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Paged attempt history of the authenticated student in a course cohort")
public record StudentAttemptHistoryResponse(
        @Schema(description = "Challenges in the requested page with attempt details")
        List<CourseGradeChallengeResponse> data,

        @Schema(description = "Pagination metadata")
        AttemptHistoryPaginationResponse pagination,

        @Schema(description = "Course-wide summary of student grade and progress")
        AttemptHistorySummaryResponse summary,

        @Schema(description = "Focus target resolution when challenge_id was queried")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        AttemptHistoryFocusResponse focus,

        @Schema(description = "Operation success flag, always true")
        boolean success,

        @Schema(description = "Instant the response was generated")
        LocalDateTime timestamp) {
}
