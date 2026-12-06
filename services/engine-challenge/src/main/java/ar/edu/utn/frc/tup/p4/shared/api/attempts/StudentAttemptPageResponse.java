package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/** Paginated own attempts across all courses and challenges.
 * @param content attempts on this page
 * @param page zero-based page
 * @param size page size
 * @param totalElements matching attempt count
 * @param totalPages matching page count
 */
public record StudentAttemptPageResponse(
        List<StudentAttemptResponse> content,
        int page,
        int size,
        @JsonProperty("total_elements")
        long totalElements,
        @JsonProperty("total_pages")
        int totalPages
) {
}
