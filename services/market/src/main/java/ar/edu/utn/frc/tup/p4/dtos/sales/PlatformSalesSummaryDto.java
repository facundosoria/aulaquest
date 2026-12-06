package ar.edu.utn.frc.tup.p4.dtos.sales;

import ar.edu.utn.frc.tup.p4.models.enums.SummaryDataStatus;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * What was sold in the marketplaces of every course in a period, for the
 * global dashboard (issue #272). Same counters as {@link CourseSalesSummaryDto}
 * added over the courses: it carries no student data.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Sales summary of every course marketplace for a period, the sum of the course summaries")
public class PlatformSalesSummaryDto {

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
     * Instant the summary was computed, in UTC.
     */
    @JsonFormat(shape = JsonFormat.Shape.STRING)
    @Schema(description = "Instant the summary was computed (ISO-8601 UTC)", example = "2026-10-25T12:00:00Z")
    @JsonProperty("generated_at")
    private Instant generatedAt;

    /**
     * Whether any closed order fell in the period.
     */
    @Schema(description = "NO_DATA when no purchase closed in the period (the counters are then zero), OK otherwise",
            example = "OK")
    private SummaryDataStatus status;

    /**
     * Coins spent on the confirmed purchases of the period.
     */
    @Schema(description = "Coins spent on confirmed purchases, the sum over the courses", example = "5400.00")
    @JsonProperty("total_coins_spent")
    private BigDecimal totalCoinsSpent;

    /**
     * Purchases that ended confirmed.
     */
    @Schema(description = "Confirmed purchases, the sum over the courses", example = "96")
    @JsonProperty("confirmed_orders")
    private long confirmedOrders;

    /**
     * Purchases that ended rejected, cancelled or expired.
     */
    @Schema(description = "Failed purchases, the sum of the counts in failures", example = "11")
    @JsonProperty("failed_orders")
    private long failedOrders;

    /**
     * Courses with at least one confirmed purchase in the period.
     */
    @Schema(description = "Courses with at least one confirmed purchase in the period", example = "4")
    @JsonProperty("courses_with_sales")
    private long coursesWithSales;

    /**
     * Best-selling offers of the platform, at most ten.
     */
    @Schema(description = "Best-selling offers of the platform in the period, most units first, at most 10")
    @JsonProperty("top_offers")
    private List<PlatformOfferSalesDto> topOffers;

    /**
     * Failed purchases grouped by reason, most frequent first.
     */
    @Schema(description = "Failed purchases grouped by reason, most frequent first")
    private List<FailureCountDto> failures;
}
