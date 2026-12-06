package ar.edu.utn.frc.tup.p4.reporting.dtos.overview;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

/**
 * Share of the resolved challenges that were passed.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ApprovalRateDto {

    /** Whether the value is shown. */
    private OverviewStatus status;

    /** Passed over resolved, from 0 to 100 with one decimal; null when hidden. */
    private BigDecimal pct;

    /** Challenges passed plus failed, or null when hidden. */
    @JsonProperty("resolved_challenges")
    private Long resolvedChallenges;
}
