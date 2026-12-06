package ar.edu.utn.frc.tup.p4.criteria.model;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * Result of evaluating one criterion on one solution.
 *
 * @param status state of the criterion
 * @param score 0 to 100, only when the status is COMPLETED
 * @param coverage how fully the language adapter covers the criterion
 * @param evidence findings, capped at {@link #MAX_EVIDENCE}
 * @param totalFindings how many findings there were before the cap
 * @param interpretation how the criterion was read: which files, what was counted, thresholds
 * @param measures raw numbers behind the score, as text
 * @param tool name of the tool that produced it
 * @param toolVersion exact version of that tool
 * @param reason why the criterion is pending or not applicable; null otherwise
 */
@SuppressWarnings("PMD.CommentSize")
public record CriterionOutcome(CriterionStatus status, BigDecimal score, Applicability coverage,
        List<Evidence> evidence, int totalFindings, List<String> interpretation, Map<String, String> measures,
        String tool, String toolVersion, String reason) {

    /** Most findings kept per criterion. */
    public static final int MAX_EVIDENCE = 50;

    /**
     * A scored criterion.
     * @param score the score, 0 to 100
     * @param coverage how fully the adapter covers the criterion
     * @param findings every finding, in a stable order; only the first ones are kept
     * @param interpretation how the criterion was read
     * @param measures raw numbers behind the score
     * @param tool the tool name
     * @param toolVersion the tool version
     * @return the outcome
     */
    public static CriterionOutcome completed(BigDecimal score, Applicability coverage, List<Evidence> findings,
            List<String> interpretation, Map<String, String> measures, String tool, String toolVersion) {
        return new CriterionOutcome(CriterionStatus.COMPLETED, score, coverage,
                findings.stream().limit(MAX_EVIDENCE).toList(), findings.size(), List.copyOf(interpretation),
                Map.copyOf(measures), tool, toolVersion, null);
    }

    /**
     * A criterion that could not be evaluated now.
     * @param reason why, in Spanish
     * @param tool the tool name
     * @param toolVersion the tool version
     * @return the outcome
     */
    public static CriterionOutcome pending(String reason, String tool, String toolVersion) {
        return new CriterionOutcome(CriterionStatus.PENDING, null, Applicability.APPLICABLE, List.of(), 0,
                List.of(), Map.of(), tool, toolVersion, reason);
    }

    /**
     * A criterion that does not apply to the language or to this solution.
     * @param reason why, in Spanish
     * @return the outcome
     */
    public static CriterionOutcome notApplicable(String reason) {
        return new CriterionOutcome(CriterionStatus.NOT_APPLICABLE, null, Applicability.NOT_APPLICABLE, List.of(),
                0, List.of(), Map.of(), null, null, reason);
    }
}
