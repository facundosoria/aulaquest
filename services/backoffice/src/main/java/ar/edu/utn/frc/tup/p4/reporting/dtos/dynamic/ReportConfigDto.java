package ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic;

import ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotEmpty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;
import java.util.List;

// Jackson uses the no-args creator and keeps the list defaults.
/** Dynamic report definition shared by runs and saved templates. */
@Getter
@Setter
@AllArgsConstructor
@Builder
@SuppressWarnings("PMD.UnusedAssignment")
public class ReportConfigDto {

    /** Course to report on, or null for a platform report. */
    @JsonProperty("course_id")
    @JsonAlias("courseId")
    private String courseId;

    /** Metrics to compute and return. */
    @NotEmpty
    @Builder.Default
    private List<ReportMetric> metrics = List.of();

    /** Dimensions to group by. */
    @Builder.Default
    @JsonProperty("group_by")
    @JsonAlias("groupBy")
    private List<ReportDimension> groupBy = List.of();

    /** Optional filter by student risk level. */
    @Builder.Default
    @JsonProperty("risk_levels")
    @JsonAlias("riskLevels")
    private List<RiskLevel> riskLevels = List.of();

    /** Start of the period, inclusive. */
    private LocalDate from;

    /** End of the period, inclusive. */
    private LocalDate to;

    /** Jackson creator that preserves defaults for omitted fields. */
    @JsonCreator
    public ReportConfigDto() {
        this.metrics = List.of();
        this.groupBy = List.of();
        this.riskLevels = List.of();
    }

    /**
     * Checks that the end of the optional period does not precede its start.
     *
     * @return false only when {@code to} is before {@code from}
     */
    @JsonIgnore
    @Schema(hidden = true)
    @AssertTrue(message = "The period must not end before it starts")
    public boolean isPeriodOrdered() {
        return from == null || to == null || !to.isBefore(from);
    }
}
