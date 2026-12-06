package ar.edu.utn.frc.tup.p4.reporting.dtos.export;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;
import java.util.List;

/**
 * Period and courses of an ORGANIZATION_SUMMARY export. Both dates are
 * inclusive days.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class OrganizationSummaryFiltersDto {

    /** Largest number of courses one summary prints. */
    public static final int MAX_COURSES = 200;

    /** Largest number of days one summary covers, both ends included. */
    public static final int MAX_PERIOD_DAYS = 366;

    /** First day of the period, inclusive. */
    @NotNull(message = "period.from is mandatory")
    private LocalDate from;

    /** Last day of the period, inclusive. */
    @NotNull(message = "period.to is mandatory")
    private LocalDate to;

    /** Courses the caller read for the organization; at most MAX_COURSES. */
    @JsonProperty("courses")
    @Valid
    @Size(max = MAX_COURSES, message = "courses must have at most 200 items")
    private List<CourseSummaryItemDto> courses;
}
