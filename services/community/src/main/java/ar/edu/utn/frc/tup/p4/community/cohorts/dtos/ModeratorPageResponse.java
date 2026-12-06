package ar.edu.utn.frc.tup.p4.community.cohorts.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import java.util.UUID;

/**
 * One page of the moderators history of a cohort.
 * @param items assignments of the page, in the requested order
 * @param page zero-based page index
 * @param size requested page size
 * @param total assignments matching the filters
 * @param activeStudentIds students with a valid assignment in the whole cohort, whatever the
 *     filters: the front cannot designate them again (409) and leaves them out of its picker
 */
// One @param per record component exceeds the PMD comment size limit.
@SuppressWarnings("PMD.CommentSize")
public record ModeratorPageResponse(
        @JsonProperty("items") List<ModeratorAssignmentResponse> items,
        @JsonProperty("page") int page,
        @JsonProperty("size") int size,
        @JsonProperty("total") long total,
        @JsonProperty("active_student_ids") List<UUID> activeStudentIds
) {
}
