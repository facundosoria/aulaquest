package ar.edu.utn.frc.tup.p4.reporting.dtos.kpi;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.List;

/**
 * One page of the CSAT KPIs by course of the platform view (HU13). The names
 * and the dates of the courses live in Courses, so the admin screen resolves
 * them and sends the identifiers that match its search, in the order it wants
 * them when it sorts by name. The metrics and the status are sorted here.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CourseKpiPageRequestDto {

    /** Largest page size. */
    public static final int MAX_SIZE = 100;

    /** Page size when the caller sends none. */
    public static final int DEFAULT_SIZE = 20;

    /** Largest page index, so page * size always fits an int offset. */
    public static final int MAX_PAGE = 1_000_000;

    /** Most course identifiers one request may list. */
    public static final int MAX_COURSE_IDS = 5000;

    /** Longest course identifier, as reporting stores it. */
    public static final int MAX_COURSE_ID_LENGTH = 64;

    /** Allowed status values, any case; blank applies no filter. */
    public static final String STATUS_PATTERN =
            "^(?i)(\\s*|available|insufficient_sample|available_after_course_close|no_data)$";

    /** Allowed sort values, any case; blank keeps the order of the request. */
    public static final String SORT_PATTERN = "^(?i)(\\s*|(course_id|satisfied_pct|detractor_pct|responses"
            + "|abstentions|nps|participation|status)(,(asc|desc))?)$";

    /** Courses to list, in the order to show them; null lists every course. */
    @JsonProperty("course_ids")
    @Size(max = MAX_COURSE_IDS, message = "course_ids must list at most 5000 courses")
    @ArraySchema(arraySchema = @Schema(description = "Courses to list, in the order to show them when no "
            + "sort is given. Absent lists every course of the organization; empty lists none"),
            schema = @Schema(example = "6f1c2d4e-0000-4000-8000-000000000001"))
    private List<@NotBlank(message = "course_ids must not hold blank values")
            @Size(max = MAX_COURSE_ID_LENGTH, message = "course_ids values must be at most 64 characters")
            String> courseIds;

    /** Optional status filter. */
    @Pattern(regexp = STATUS_PATTERN, message = "status must be AVAILABLE, INSUFFICIENT_SAMPLE, "
            + "AVAILABLE_AFTER_COURSE_CLOSE or NO_DATA")
    @Schema(description = "Only the courses whose values are in this status, any case. Absent or blank "
            + "applies no filter", example = "AVAILABLE")
    private String status;

    /** Requested order: a column, optionally followed by ,asc or ,desc. */
    @Pattern(regexp = SORT_PATTERN, message = "sort must be course_id, satisfied_pct, detractor_pct, "
            + "responses, abstentions, nps, participation or status, optionally followed by ,asc or ,desc")
    @Schema(description = "Order of the rows, optionally followed by ,asc or ,desc. A hidden value goes "
            + "last in both directions; ties keep the order of the request. Absent keeps the order of "
            + "course_ids, or the course id when course_ids is absent", example = "satisfied_pct,desc")
    private String sort;

    /** Zero-based page index. */
    @Min(value = 0, message = "page must be greater than or equal to 0")
    @Max(value = MAX_PAGE, message = "page must be between 0 and 1000000")
    @Schema(description = "Zero-based page index (0 to 1000000)", defaultValue = "0")
    private Integer page;

    /** Items per page. */
    @Min(value = 1, message = "size must be between 1 and 100")
    @Max(value = MAX_SIZE, message = "size must be between 1 and 100")
    @Schema(description = "Items per page (1 to 100)", defaultValue = "20")
    private Integer size;

    /**
     * Effective page index.
     *
     * @return the requested page, 0 when omitted
     */
    public int resolvedPage() {
        return page == null ? 0 : page;
    }

    /**
     * Effective page size.
     *
     * @return the requested size, 20 when omitted
     */
    public int resolvedSize() {
        return size == null ? DEFAULT_SIZE : size;
    }
}
