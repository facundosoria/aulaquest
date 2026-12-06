package ar.edu.utn.frc.tup.p4.reporting.dtos.kpi;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.Map;

/**
 * Net Promoter Score (NPS) metrics in the survey KPI response.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class NpsKpiDto {

    /** Net Promoter Score (-100 to 100), rounded to 1 decimal. */
    private BigDecimal score;

    /** Share of promoters (scores 9 and 10). */
    @JsonProperty("promoters_pct")
    private BigDecimal promotersPct;

    /** Share of passives (scores 7 and 8). */
    @JsonProperty("passives_pct")
    private BigDecimal passivesPct;

    /** Share of detractors (scores 1 through 6). */
    @JsonProperty("detractors_pct")
    private BigDecimal detractorsPct;

    /** Total answers received to the NPS question. */
    private int responses;

    /** Answers per score from 1 to 10. */
    @Builder.Default
    private Map<String, Long> distribution = Map.of();
}
