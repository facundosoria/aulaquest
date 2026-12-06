package ar.edu.utn.frc.tup.p4.reporting.services.risk;

import ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.ArrayList;
import java.util.List;

/**
 * Result of an academic risk classification.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RiskEvaluationResult {

    /** Calculated academic risk level. */
    private RiskLevel riskLevel;

    /** Factor identifiers explaining why this level was assigned. */
    @Builder.Default
    private List<String> riskFactors = new ArrayList<>();

    /**
     * Formats factors as comma-separated string, or null if empty.
     *
     * @return comma-separated risk factors or null
     */
    public String getJoinedRiskFactors() {
        if (riskFactors == null || riskFactors.isEmpty()) {
            return null;
        }
        return String.join(",", riskFactors);
    }
}
