package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import org.springframework.data.domain.Page;

/**
 * Page of grade revisions or of their contradictions, in the snake_case shape of the other
 * engine listings.
 *
 * @param <T> revision or contradiction body
 * @param content items in this page
 * @param page zero-based page number
 * @param size requested page size
 * @param totalElements total items
 * @param totalPages total pages
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Page of grade revisions or contradictions")
public record GradeRevisionPageResponse<T>(
        List<T> content,
        int page,
        int size,
        @JsonProperty("total_elements")
        long totalElements,
        @JsonProperty("total_pages")
        int totalPages) {

    /** Copies a query page into the HTTP shape.
     * @param <T> item body
     * @param page query result
     * @return page body
     */
    public static <T> GradeRevisionPageResponse<T> of(Page<T> page) {
        return new GradeRevisionPageResponse<>(List.copyOf(page.getContent()), page.getNumber(), page.getSize(),
                page.getTotalElements(), page.getTotalPages());
    }
}
