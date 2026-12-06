package ar.edu.utn.frc.tup.p4.engine.rubric.plan;

import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanCalculator.CalculatedGrade;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanCalculator.WeightedItem;

import java.math.BigDecimal;
import java.util.List;

/**
 * Turns the weighted result of a plan run into the result that is actually published once the mandatory condition
 * of the challenge type (bug fixing: the no-regression rule; refactoring: preserved behavior and the frozen policy)
 * is taken into account.
 *
 * <p>The gate is a veto, not a weighted criterion: when it failed, no weight, preset, library selection or LLM score
 * can compensate for it. The generic {@link GradingPlanCalculator} stays untouched and unaware of challenge types;
 * this class only post-processes its result, and only when a gate was recorded as failed. A missing gate (a legacy
 * run, another challenge type) or a gate that held returns the very same calculated result.
 *
 * <p>The effective result mirrors the legacy treatment of a failed gate (quality zero, not approved) and stays
 * representable for Motor, which recalculates the grade from the announced criteria: the grade is zero, every
 * applicable criterion is announced with a zero score, and the minima are recalculated from those scores so the
 * minimum verdict still matches the criteria it summarises. The weighted scores remain available to the caller as
 * the explanation.
 */
@SuppressWarnings("PMD.CommentSize")
public final class GradingPlanTypeGate {
    /** The grade of a run whose mandatory condition failed. */
    private static final BigDecimal ZERO_GRADE = BigDecimal.ZERO.setScale(2);

    private GradingPlanTypeGate() {
        throw new AssertionError("Cannot instantiate GradingPlanTypeGate");
    }

    /**
     * The two views of one plan run.
     * @param effective what is published and announced
     * @param explanatory the weighted result the criteria produced, kept to explain the effective one
     * @param gateFailed whether a recorded mandatory condition failed
     */
    public record Outcome(CalculatedGrade effective, CalculatedGrade explanatory, boolean gateFailed) { }

    /**
     * Applies the recorded gate to a calculated result.
     * @param calculated the result of the generic calculator
     * @param gateMet whether the mandatory condition held; null when none was recorded
     * @return the effective and explanatory results
     */
    public static Outcome apply(CalculatedGrade calculated, Boolean gateMet) {
        if (gateMet == null || gateMet) {
            return new Outcome(calculated, calculated, false);
        }
        List<WeightedItem> zeroed = calculated.items().stream().map(GradingPlanTypeGate::zeroed).toList();
        List<String> belowMinimum = zeroed.stream().filter(GradingPlanTypeGate::belowMinimum)
                .map(value -> value.item().itemId()).toList();
        CalculatedGrade effective = new CalculatedGrade(ZERO_GRADE, false, belowMinimum, zeroed);
        return new Outcome(effective, calculated, true);
    }

    /**
     * The published grade for a grade that was already calculated and only needs the gate applied.
     * @param calculated the weighted grade
     * @param gateMet whether the mandatory condition held; null when none was recorded
     * @return the same grade when the gate is null or held, zero when it failed
     */
    public static BigDecimal effectiveGrade(BigDecimal calculated, Boolean gateMet) {
        return gateMet != null && !gateMet ? ZERO_GRADE : calculated;
    }

    private static WeightedItem zeroed(WeightedItem value) {
        if (!value.applicable()) {
            return value;
        }
        return new WeightedItem(value.item(), BigDecimal.ZERO, value.effectiveWeight(), BigDecimal.ZERO,
                BigDecimal.ZERO, true);
    }

    private static boolean belowMinimum(WeightedItem value) {
        BigDecimal minimum = value.item().minimum();
        return value.applicable() && minimum != null && value.score().compareTo(minimum) < 0;
    }
}
