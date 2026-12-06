package ar.edu.utn.frc.tup.p4.dtos.course;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * Paginated envelope of course cohorts as reported by Cursos
 * (US-7382 T01; {@code CourseCohortPageResponseDto}).
 *
 * <p>Wire names are declared per field: snake_case is the contract
 * and camelCase is tolerated. Unknown fields are ignored.</p>
 *
 * @param content       items in the current page
 * @param page          current page index (0-based)
 * @param size          page size
 * @param totalElements total number of elements across all pages
 * @param totalPages    total number of pages
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record CourseCohortPageResponseDto(
        @JsonProperty("content")
        List<CourseCohortItemResponseDto> content,

        @JsonProperty("page")
        Integer page,

        @JsonProperty("size")
        Integer size,

        @JsonProperty("total_elements") @JsonAlias("totalElements")
        Long totalElements,

        @JsonProperty("total_pages") @JsonAlias("totalPages")
        Integer totalPages
) {
    /**
     * Compact constructor guaranteeing that {@code content} is never null.
     */
    public CourseCohortPageResponseDto {
        if (content == null) {
            content = List.of();
        }
    }
}
