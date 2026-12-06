package ar.edu.utn.frc.tup.p4.models.goals;

import lombok.Builder;

import java.math.BigDecimal;

/**
 * Result of computing a student's contribution to a collective goal
 * (D13, US-9473 T02). Amounts are at the goal amount scale.
 *
 * @param requested whole coins the student asked to contribute
 * @param effective whole coins actually committed after trimming
 * @param firstContribution {@code true} when the student has no
 *        contribution or a rejected one, so the hold is created; otherwise
 *        the existing hold is increased
 */
@Builder
public record GoalContributionCalculation(
        BigDecimal requested,
        BigDecimal effective,
        boolean firstContribution
) {
}
