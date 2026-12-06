package ar.edu.utn.frc.tup.p4.reporting.dtos.kpi;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

/**
 * Participation metrics in the survey KPI response.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ParticipationKpiDto {

    /** Total students eligible to take the survey. */
    private Integer eligible;

    /** Students who submitted a response. */
    private Integer submissions;

    /** Participation rate percentage. */
    @JsonProperty("rate_pct")
    private BigDecimal ratePct;
}
