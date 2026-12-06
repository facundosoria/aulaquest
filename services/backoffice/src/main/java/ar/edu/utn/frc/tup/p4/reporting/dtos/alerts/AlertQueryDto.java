package ar.edu.utn.frc.tup.p4.reporting.dtos.alerts;

import ar.edu.utn.frc.tup.p4.reporting.entities.AlertStatus;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Query parameters for paginated alerts lookup.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AlertQueryDto {

    /** Minimum size limit. */
    public static final int MIN_SIZE = 1;

    /** Maximum size limit. */
    public static final int MAX_SIZE = 100;

    /** Default page size. */
    public static final int DEFAULT_SIZE = 20;

    /** Optional status filter (ACTIVE, RESOLVED). */
    @Schema(description = "Optional alert status filter")
    private AlertStatus status;

    /** Optional course identifier filter. */
    @JsonProperty("course_id")
    @Schema(description = "Optional course identifier filter")
    private String courseId;

    /** Zero-based page index. */
    @Min(0)
    @Builder.Default
    @Schema(description = "Zero-based page index", defaultValue = "0")
    private Integer page = 0;

    /** Items per page. */
    @Min(MIN_SIZE)
    @Max(MAX_SIZE)
    @Builder.Default
    @Schema(description = "Items per page (1 to 100)", defaultValue = "20")
    private Integer size = DEFAULT_SIZE;
}
