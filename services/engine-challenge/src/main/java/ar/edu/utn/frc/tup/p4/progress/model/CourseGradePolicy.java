package ar.edu.utn.frc.tup.p4.progress.model;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.CourseGradeRule;
import java.util.Objects;

/**
 * Aggregation rule and approval threshold a course grade request runs with.
 *
 * <p>The engine computes; the course configures. The defaults come from the engine configuration
 * and staff requests may override them, because the rule belongs to the cohort and not to the engine.
 * Student requests always use these configured defaults.
 *
 * @param rule default aggregation rule
 * @param approvalThreshold default score a student must reach to be approved
 */
@SuppressWarnings("PMD.CommentSize")
public record CourseGradePolicy(CourseGradeRule rule, int approvalThreshold) {

    /**
     * Validates the rule and the threshold range.
     */
    public CourseGradePolicy {
        Objects.requireNonNull(rule, "rule is required");
        if (approvalThreshold < CourseGrade.MIN_THRESHOLD || approvalThreshold > CourseGrade.MAX_THRESHOLD) {
            throw new IllegalArgumentException("approvalThreshold must be between "
                    + CourseGrade.MIN_THRESHOLD + " and " + CourseGrade.MAX_THRESHOLD);
        }
    }

    /**
     * Resolves the rule to apply, falling back to the configured default.
     *
     * @param requested rule requested by the caller, or {@code null}
     * @return the requested rule, or the configured default
     */
    public CourseGradeRule ruleOrDefault(CourseGradeRule requested) {
        return requested == null ? rule : requested;
    }

    /**
     * Resolves the threshold to apply, falling back to the configured default.
     *
     * @param requested threshold requested by the caller, or {@code null}
     * @return the requested threshold, or the configured default
     */
    public int approvalThresholdOrDefault(Integer requested) {
        return requested == null ? approvalThreshold : requested;
    }
}
