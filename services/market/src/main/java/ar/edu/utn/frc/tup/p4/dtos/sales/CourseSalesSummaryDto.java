package ar.edu.utn.frc.tup.p4.dtos.sales;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * What was sold in the marketplace of one course in a period. Aggregated per
 * offer: it carries no student data.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Sales summary of a course marketplace for a period, aggregated per offer")
public class CourseSalesSummaryDto {

    /**
     * Course cohort identifier.
     */
    @Schema(description = "Course cohort identifier", example = "COURSE_PROG4_2026")
    @JsonProperty("course_id")
    private String courseId;

    /**
     * First day of the period, as requested; null when the period is open.
     */
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd")
    @Schema(description = "First day of the period (inclusive), null when not requested",
            example = "2026-09-01", nullable = true)
    private LocalDate from;

    /**
     * Last day of the period, as requested; null when the period is open.
     */
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd")
    @Schema(description = "Last day of the period (inclusive), null when not requested",
            example = "2026-09-30", nullable = true)
    private LocalDate to;

    /**
     * Coins spent on the confirmed purchases of the period.
     */
    @Schema(description = "Coins spent on confirmed purchases", example = "1200.00")
    @JsonProperty("total_coins_spent")
    private BigDecimal totalCoinsSpent;

    /**
     * Purchases that ended confirmed.
     */
    @Schema(description = "Confirmed purchases", example = "17")
    @JsonProperty("confirmed_orders")
    private long confirmedOrders;

    /**
     * Purchases that ended rejected, cancelled or expired.
     */
    @Schema(description = "Failed purchases, the sum of the counts in failures", example = "4")
    @JsonProperty("failed_orders")
    private long failedOrders;

    /**
     * Sold offers, best sellers first.
     */
    @Schema(description = "Offers sold in the period, most units first")
    private List<OfferSalesDto> offers;

    /**
     * Failed purchases grouped by reason, most frequent first.
     */
    @Schema(description = "Failed purchases grouped by reason, most frequent first")
    private List<FailureCountDto> failures;
}
