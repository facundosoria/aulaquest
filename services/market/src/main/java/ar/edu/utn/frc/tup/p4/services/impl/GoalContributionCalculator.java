package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.exceptions.ContributionAboveStudentMaxException;
import ar.edu.utn.frc.tup.p4.exceptions.ContributionBelowMinimumException;
import ar.edu.utn.frc.tup.p4.exceptions.FixedContributionAlreadyMadeException;
import ar.edu.utn.frc.tup.p4.exceptions.GoalAlreadyFundedException;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.goals.GoalContributionCalculation;
import lombok.NoArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/**
 * Computes the effective amount of a student's contribution to a collective
 * goal and the business rejection that applies (US-9473 T02): trimming
 * (D13), the fixed fee (D8) and the first-contribution minimum (D14).
 *
 * <p>Pure and stateless: it only reads the goal, locked by the caller, and
 * the student's contribution. Enrolment, the goal status and in-flight
 * contributions (D15) are checked by the caller beforehand.
 */
@Component
@NoArgsConstructor
public class GoalContributionCalculator {

    /**
     * Computes the contribution for the given goal and student.
     *
     * @param goal locked collective goal
     * @param existing student's contribution, or {@code null} if none
     * @param requested whole coins the student asks to contribute, {@code > 0}
     * @return requested and effective amounts, and whether it is the first one
     * @throws IllegalArgumentException when {@code requested} has decimals
     * @throws GoalAlreadyFundedException when nothing is missing
     * @throws FixedContributionAlreadyMadeException when a FIXED fee exists
     * @throws ContributionAboveStudentMaxException when the cap is reached
     * @throws ContributionBelowMinimumException when a first contribution is
     *         below the minimum and more than the minimum is missing
     */
    public GoalContributionCalculation calculate(
            GoalEntity goal, GoalContributionEntity existing, BigDecimal requested) {
        if (requested.stripTrailingZeros().scale() > 0) {
            throw new IllegalArgumentException(
                    "Contribution amount must be whole coins: " + requested);
        }
        BigDecimal remaining = goal.getTargetAmount().subtract(goal.getCommittedAmount());
        if (remaining.signum() <= 0) {
            throw new GoalAlreadyFundedException(goal.getId());
        }
        BigDecimal contributed = contributedBy(existing);
        boolean first = existing == null
                || existing.getStatus() == GoalContributionStatus.REJECTED;
        BigDecimal effective = goal.getContributionMode() == GoalContributionMode.FIXED
                ? fixedAmount(goal, remaining, contributed)
                : freeAmount(goal, requested, remaining, contributed, first);
        return GoalContributionCalculation.builder()
                .requested(GoalEntity.normalizeAmount(requested))
                .effective(GoalEntity.normalizeAmount(effective))
                .firstContribution(first)
                .build();
    }

    /**
     * Applies the fixed fee, trimmed to what is missing (D8).
     *
     * @param goal FIXED goal
     * @param remaining coins missing to reach the target, {@code > 0}
     * @param contributed student's confirmed plus pending coins
     * @return the effective amount
     */
    private static BigDecimal fixedAmount(
            GoalEntity goal, BigDecimal remaining, BigDecimal contributed) {
        if (contributed.signum() > 0) {
            throw new FixedContributionAlreadyMadeException(goal.getId());
        }
        return goal.getFixedAmount().min(remaining);
    }

    /**
     * Trims a free request to the remaining cap and to what is missing
     * (D13), and checks the first-contribution minimum (D14).
     *
     * @param goal FREE goal
     * @param requested whole coins asked
     * @param remaining coins missing to reach the target, {@code > 0}
     * @param contributed student's confirmed plus pending coins
     * @param first whether this is the student's first contribution
     * @return the effective amount
     */
    private static BigDecimal freeAmount(GoalEntity goal, BigDecimal requested,
            BigDecimal remaining, BigDecimal contributed, boolean first) {
        BigDecimal effective = requested.min(remaining);
        BigDecimal max = goal.getMaxPerStudent();
        if (max != null) {
            effective = effective.min(max.subtract(contributed));
        }
        if (effective.signum() <= 0) {
            throw new ContributionAboveStudentMaxException(goal.getId(), max);
        }
        BigDecimal min = goal.getMinContribution();
        if (first && min != null && effective.compareTo(min) < 0
                && remaining.compareTo(min) >= 0) {
            throw new ContributionBelowMinimumException(goal.getId(), min);
        }
        return effective;
    }

    /**
     * Returns the student's confirmed plus pending coins in the goal.
     *
     * @param existing student's contribution, or {@code null}
     * @return the contributed coins, missing amounts counting as zero
     */
    private static BigDecimal contributedBy(GoalContributionEntity existing) {
        if (existing == null) {
            return BigDecimal.ZERO;
        }
        return orZero(existing.getConfirmedAmount()).add(orZero(existing.getPendingAmount()));
    }

    /**
     * Treats a missing amount as zero.
     *
     * @param amount amount, may be {@code null}
     * @return the amount, or zero
     */
    private static BigDecimal orZero(BigDecimal amount) {
        return amount == null ? BigDecimal.ZERO : amount;
    }
}
