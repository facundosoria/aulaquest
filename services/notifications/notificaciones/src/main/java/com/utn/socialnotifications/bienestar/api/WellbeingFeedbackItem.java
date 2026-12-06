package com.utn.socialnotifications.bienestar.api;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * One praise or suggestion of a single metric.
 *
 * @param metrica component key in snake_case.
 * @param titulo short title of the copy; null when it has none.
 * @param texto resolved copy.
 * @param accion button of a suggestion; absent on a praise.
 * @param comparacion optional comparison against a reference value.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@SuppressWarnings("PMD.CommentSize")
public record WellbeingFeedbackItem(
        String metrica,
        String titulo,
        String texto,
        WellbeingActionView accion,
        WellbeingComparisonView comparacion) {
}
