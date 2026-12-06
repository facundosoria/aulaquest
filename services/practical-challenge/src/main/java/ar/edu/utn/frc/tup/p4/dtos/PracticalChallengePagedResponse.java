package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * Paged response of practical challenge summaries.
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class PracticalChallengePagedResponse {

    /**
     * Items of the page.
     */
    private List<PracticalChallengeSummaryResponse> content;

    /**
     * 0-based page index.
     */
    private int page;

    /**
     * Page size.
     */
    private int size;

    /**
     * Total number of elements across all pages.
     */
    @JsonProperty("total_elements")
    private long totalElements;

    /**
     * Total number of pages.
     */
    @JsonProperty("total_pages")
    private int totalPages;

    /**
     * Whether this is the last page.
     */
    private boolean last;
}
