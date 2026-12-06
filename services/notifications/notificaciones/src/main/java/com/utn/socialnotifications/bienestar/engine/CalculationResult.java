package com.utn.socialnotifications.bienestar.engine;

import com.utn.socialnotifications.bienestar.model.WellbeingState;
import java.util.List;
import java.util.Objects;

/**
 * Outcome of one calculation.
 *
 * @param hasData false when no component could be calculated; the API answers "sin datos suficientes".
 * @param score final score; null when there is no data.
 * @param state resulting state; null when there is no data.
 * @param components the four components, excluded ones included, in publishing order.
 * @param weakest lowest component; null when the student is balanced or there is no data.
 */
@SuppressWarnings("PMD.CommentSize")
public record CalculationResult(
        boolean hasData,
        Integer score,
        WellbeingState state,
        List<ComponentResult> components,
        WeakestComponent weakest) {

    /**
     * Validates and copies the result.
     *
     * @param hasData whether there was data.
     * @param score final score.
     * @param state resulting state.
     * @param components component list.
     * @param weakest weakest component.
     */
    public CalculationResult {
        components = List.copyOf(Objects.requireNonNull(components, "components must not be null"));
    }

    /**
     * Builds the outcome of a calculation without any usable component.
     *
     * @param components the four components, all excluded.
     * @return empty result.
     */
    public static CalculationResult empty(final List<ComponentResult> components) {
        return new CalculationResult(false, null, null, components, null);
    }
}
