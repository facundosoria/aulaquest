package ar.edu.utn.frc.tup.p4.dtos.manage;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * Catalog summary of one course cohort, shown on the cohort cards of the
 * marketplace cohort picker.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Catalog summary of a course cohort for the marketplace cohort picker")
public class CourseCatalogSummaryDto {

    /**
     * Course cohort identifier.
     */
    @Schema(description = "Course cohort identifier", example = "COURSE_PROG4_2026")
    @JsonProperty("course_id")
    private String courseId;

    /**
     * Offers currently published in the storefront.
     */
    @Schema(description = "Offers active, not deleted and not expired", example = "4")
    @JsonProperty("active_offers")
    private long activeOffers;

    /**
     * Offers not published: paused by the professor or expired.
     */
    @Schema(description = "Offers paused or expired, not deleted", example = "1")
    @JsonProperty("inactive_offers")
    private long inactiveOffers;

    /**
     * Most recent update of any offer of the course; null when the course
     * has no offers.
     */
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ss")
    @Schema(description = "Last catalog update timestamp, null when the course has no offers",
            example = "2026-09-22T12:00:00", nullable = true)
    @JsonProperty("last_updated_at")
    private LocalDateTime lastUpdatedAt;
}
