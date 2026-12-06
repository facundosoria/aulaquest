package ar.edu.utn.frc.tup.p4.reporting.dtos.export;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.List;

/**
 * Paginated cohort catalog answered by course-service (T02) on
 * GET /api/course/course-cohorts/by-organization.
 */
@Getter
@Setter
@NoArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class T02OrganizationCohortPageDto {

    /** Cohorts returned on this page. */
    private List<T02CourseCohortDto> content;

    /** Zero-based index of this page. */
    private Integer page;

    /** Total number of non-deleted cohorts in the organization. */
    @JsonProperty("total_elements")
    private Long totalElements;

    /** Total number of pages in the catalog. */
    @JsonProperty("total_pages")
    private Integer totalPages;
}
