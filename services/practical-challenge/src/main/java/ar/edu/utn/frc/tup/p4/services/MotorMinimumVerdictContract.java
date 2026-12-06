package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanCalculator;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanMotorContract;
import ar.edu.utn.frc.tup.p4.exceptions.GradingPlanConflictException;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Practical side of the agreed minimum-verdict contract, as merged by Motor and Roadmap.
 *
 * <p>The consumer stores the original constraint, vetoes approval without changing the grade and
 * keeps it through grade-only rectifications. This adapter checks, with local policy only, that the
 * fact Practical is about to announce is the one that contract describes: a complete global result
 * whose minimum verdict matches the criteria it summarises. It performs no I/O and does not claim
 * that a deployed consumer has been verified.
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor"})
public class MotorMinimumVerdictContract implements GradingPlanMotorContract {

    /**
     * Rejects an announcement the agreed contract cannot represent.
     * @param attemptId original attempt
     * @param correctionId stable resolvable global correction identity
     * @param grade complete numeric result, including suggested verdict and minima
     */
    @Override
    public void requireCompatible(String attemptId, UUID correctionId, GradingPlanCalculator.CalculatedGrade grade) {
        if (attemptId == null || correctionId == null || grade == null || grade.automaticGrade() == null
                || grade.items() == null || grade.items().isEmpty()) {
            throw new GradingPlanConflictException("The global result is not representable for the Motor contract");
        }
        boolean anyBelowMinimum = grade.items().stream().anyMatch(item -> belowMinimum(item));
        if (anyBelowMinimum == grade.failedMinimumItemIds().isEmpty()) {
            throw new GradingPlanConflictException("The minimum verdict does not match the resolved criteria");
        }
    }

    private static boolean belowMinimum(GradingPlanCalculator.WeightedItem value) {
        if (value == null || value.item() == null) {
            return true;
        }
        if (!value.applicable()) {
            return false;
        }
        BigDecimal minimum = value.item().minimum();
        return minimum != null && value.score().compareTo(minimum) < 0;
    }
}
