package ar.edu.utn.frc.tup.p4.reporting.dtos.overview;

import ar.edu.utn.frc.tup.p4.reporting.dtos.freshness.DataFreshnessDto;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;

/**
 * Snapshot of the platform for the global dashboard (B3, tpi-backoffice#250).
 * Aggregates only: it never carries a student, a course id or a course name.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PlatformOverviewDto {

    /** When the snapshot was computed, in UTC. */
    @JsonProperty("generated_at")
    private OffsetDateTime generatedAt;

    /** Freshness of the read model behind the snapshot (HU10). */
    private DataFreshnessDto freshness;

    /** Enrollments per risk level. */
    @JsonProperty("risk_distribution")
    private RiskDistributionDto riskDistribution;

    /** Distinct students and recent activity. */
    @JsonProperty("active_students")
    private ActiveStudentsDto activeStudents;

    /** Share of resolved challenges that were passed. */
    @JsonProperty("approval_rate")
    private ApprovalRateDto approvalRate;

    /** Alerts still active, per indicator. */
    @JsonProperty("open_alerts")
    private OpenAlertsDto openAlerts;
}
