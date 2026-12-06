package ar.edu.utn.frc.tup.p4.reporting.dtos.kpi;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

/**
 * Reference targets for the survey KPIs.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CsatTargetsDto {

    /** Reference target for satisfied respondents. */
    @JsonProperty("satisfied_pct")
    private BigDecimal satisfiedPct;

    /** Reference target for detractors. */
    @JsonProperty("detractor_pct")
    private BigDecimal detractorPct;
}
