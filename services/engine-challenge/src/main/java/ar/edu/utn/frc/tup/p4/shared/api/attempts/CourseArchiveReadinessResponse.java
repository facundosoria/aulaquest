package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * Cohort archive readiness based on the attempts persisted by the engine.
 * @param courseId Courses courseCohortId
 * @param ready whether no open attempts or required scores remain
 * @param openCount attempts awaiting closure
 * @param missingScoreCount completed attempts without a definitive academic score
 * @param completedResultCount completed attempts with a definitive academic score
 */
public record CourseArchiveReadinessResponse(
        @JsonProperty("course_id")
        UUID courseId,
        boolean ready,
        @JsonProperty("open_count")
        long openCount,
        @JsonProperty("missing_score_count")
        long missingScoreCount,
        @JsonProperty("completed_result_count")
        long completedResultCount) {
}
