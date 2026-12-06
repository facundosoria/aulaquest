package ar.edu.utn.frc.tup.p4.dtos.course;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * Paginated envelope of cohort participants as reported by Cursos
 * (US-9479 T02 / Task-9560).
 *
 * <p>Wire names are declared per field: snake_case is the contract
 * and camelCase is tolerated. Unknown fields are ignored.</p>
 *
 * @param content    items in the current page
 * @param totalPages total number of pages
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record CohortParticipantPageResponseDto(
        @JsonProperty("content")
        List<CohortParticipantResponseDto> content,

        @JsonProperty("total_pages") @JsonAlias("totalPages")
        Integer totalPages
) {
    /**
     * Compact constructor guaranteeing that {@code content} is never null.
     */
    public CohortParticipantPageResponseDto {
        if (content == null) {
            content = List.of();
        }
    }
}
