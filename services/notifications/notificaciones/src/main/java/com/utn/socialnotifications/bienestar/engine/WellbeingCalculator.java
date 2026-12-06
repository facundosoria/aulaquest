package com.utn.socialnotifications.bienestar.engine;

import com.utn.socialnotifications.bienestar.model.WellbeingParams;
import com.utn.socialnotifications.bienestar.model.WellbeingState;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Component;

/**
 * Turns the stored signals into the score, the state and the weakest component.
 *
 * <p>Pure orchestration: the component formulas live in {@link ComponentScorer}. Missing components
 * drop out and the remaining weights are redistributed proportionally, exactly as the product
 * defined. When nothing can be calculated the result carries no score and no state.</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class WellbeingCalculator {

    /** Scale used before rounding the final score. */
    private static final int DIVISION_SCALE = 4;

    /** Component formulas. */
    private final ComponentScorer scorer;

    /**
     * Creates the calculator.
     *
     * @param componentScorer component formulas.
     */
    public WellbeingCalculator(final ComponentScorer componentScorer) {
        this.scorer = Objects.requireNonNull(componentScorer, "componentScorer must not be null");
    }

    /**
     * Calculates the wellbeing of one student in one course.
     *
     * @param params editable parameters to apply.
     * @param input normalized signals.
     * @param previousState state of the last calculation; null on the first one, which disables
     *                      hysteresis and applies the base thresholds.
     * @return score, state, components and weakest key.
     */
    public CalculationResult calculate(final WellbeingParams params, final CalculationInput input,
                                       final WellbeingState previousState) {
        final ComponentResult progress = scorer.progress(params.weights().progress(), input);
        final ComponentResult xp = scorer.xp(params.weights().xp(), input);
        final LivesConstancyOutcome livesConstancy = scorer.livesConstancy(
                params.weights().livesConstancy(), params, input);
        final ComponentResult ai = scorer.ai(params.weights().ai(), params, input);
        final List<ComponentResult> components = List.of(progress, xp, livesConstancy.component(), ai);

        final List<ComponentResult> available = components.stream()
                .filter(component -> !component.excluded())
                .toList();
        if (available.isEmpty()) {
            return CalculationResult.empty(components);
        }

        final BigDecimal totalWeight = available.stream()
                .map(ComponentResult::weight)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (totalWeight.compareTo(BigDecimal.ZERO) == 0) {
            return CalculationResult.empty(components);
        }

        final int score = score(available, totalWeight);
        final WeakestComponent weakest = weakest(params, progress, xp, livesConstancy, ai);
        final WellbeingState state = resolveState(params, previousState, score);
        return new CalculationResult(true, score, state, components, weakest);
    }

    /**
     * Calculates the final score by redistributing the weights of the available components.
     *
     * @param available components that could be calculated.
     * @param totalWeight sum of the weights of the available components.
     * @return rounded score, zero to one hundred.
     */
    private int score(final List<ComponentResult> available, final BigDecimal totalWeight) {
        BigDecimal weighted = BigDecimal.ZERO;
        for (final ComponentResult component : available) {
            weighted = weighted.add(component.contribution());
        }
        return weighted.divide(totalWeight, DIVISION_SCALE, RoundingMode.HALF_UP)
                .setScale(0, RoundingMode.HALF_UP)
                .intValue();
    }

    /**
     * Chooses the weakest component, or none when the student is balanced.
     *
     * @param params editable parameters.
     * @param progress progress result.
     * @param xp experience result.
     * @param livesConstancy lives and constancy outcome.
     * @param ai AI usage result.
     * @return weakest key or null.
     */
    private WeakestComponent weakest(final WellbeingParams params, final ComponentResult progress,
                                     final ComponentResult xp, final LivesConstancyOutcome livesConstancy,
                                     final ComponentResult ai) {
        final List<WeakestCandidate> candidates = candidates(progress, xp, livesConstancy, ai);
        if (candidates.isEmpty()) {
            return null;
        }
        WeakestCandidate lowest = candidates.getFirst();
        WeakestCandidate highest = candidates.getFirst();
        for (final WeakestCandidate candidate : candidates) {
            if (isLower(candidate, lowest)) {
                lowest = candidate;
            }
            if (candidate.note() > highest.note()) {
                highest = candidate;
            }
        }
        final double gap = highest.note() - lowest.note();
        return gap < params.messageRules().specificMessageMinGap() ? null : lowest.key();
    }

    /**
     * Collects the available components and sub-notes that compete for the weakest key.
     *
     * @param progress progress result.
     * @param xp experience result.
     * @param livesConstancy lives and constancy outcome.
     * @param ai AI usage result.
     * @return candidates, one per available note.
     */
    private List<WeakestCandidate> candidates(final ComponentResult progress, final ComponentResult xp,
                                              final LivesConstancyOutcome livesConstancy,
                                              final ComponentResult ai) {
        final List<WeakestCandidate> candidates = new ArrayList<>();
        addAvailable(candidates, WeakestComponent.AVANCE, progress);
        addAvailable(candidates, WeakestComponent.XP, xp);
        if (livesConstancy.livesNote() != null) {
            candidates.add(new WeakestCandidate(WeakestComponent.VIDAS, livesConstancy.livesNote(),
                    livesConstancy.component().weight()));
        }
        if (livesConstancy.constancyNote() != null) {
            candidates.add(new WeakestCandidate(WeakestComponent.CONSTANCIA, livesConstancy.constancyNote(),
                    livesConstancy.component().weight()));
        }
        addAvailable(candidates, WeakestComponent.IA, ai);
        return candidates;
    }

    /**
     * Adds a component when it could be calculated.
     *
     * @param candidates accumulator.
     * @param key weakest key of the component.
     * @param component component result.
     */
    private void addAvailable(final List<WeakestCandidate> candidates, final WeakestComponent key,
                              final ComponentResult component) {
        if (!component.excluded()) {
            candidates.add(new WeakestCandidate(key, component.note(), component.weight()));
        }
    }

    /**
     * Returns whether a candidate is lower than the reference, breaking ties by heavier weight.
     *
     * @param candidate candidate to compare.
     * @param reference current lowest candidate.
     * @return true when the candidate must replace the reference.
     */
    private boolean isLower(final WeakestCandidate candidate, final WeakestCandidate reference) {
        return candidate.note() < reference.note()
                || (candidate.note().equals(reference.note())
                && candidate.weight().compareTo(reference.weight()) > 0);
    }

    /**
     * Resolves the state: base limits on the first calculation, hysteresis afterwards.
     *
     * <p>With a previous state the transitions are the ones the product defined, one step at a time:
     * a sad student that jumps straight to ninety becomes neutral first and only reaches happy on a
     * later calculation.</p>
     *
     * @param params editable parameters.
     * @param previousState state of the last calculation; null on the first one.
     * @param score calculated score.
     * @return resulting state.
     */
    private WellbeingState resolveState(final WellbeingParams params, final WellbeingState previousState,
                                        final int score) {
        if (previousState == null) {
            if (score <= params.baseThresholds().sadMax()) {
                return WellbeingState.TRISTE;
            }
            if (score >= params.baseThresholds().happyMin()) {
                return WellbeingState.FELIZ;
            }
            return WellbeingState.NEUTRO;
        }
        if (previousState == WellbeingState.TRISTE) {
            return score >= params.hysteresis().upToNeutral() ? WellbeingState.NEUTRO : WellbeingState.TRISTE;
        }
        if (previousState == WellbeingState.FELIZ) {
            return score < params.hysteresis().downToNeutral() ? WellbeingState.NEUTRO : WellbeingState.FELIZ;
        }
        if (score < params.hysteresis().downToSad()) {
            return WellbeingState.TRISTE;
        }
        if (score >= params.hysteresis().upToHappy()) {
            return WellbeingState.FELIZ;
        }
        return WellbeingState.NEUTRO;
    }

    /**
     * Candidate of the weakest selector.
     *
     * @param key component key.
     * @param note component note.
     * @param weight configured weight, used to break ties.
     */
    private record WeakestCandidate(WeakestComponent key, Double note, BigDecimal weight) {
    }
}
