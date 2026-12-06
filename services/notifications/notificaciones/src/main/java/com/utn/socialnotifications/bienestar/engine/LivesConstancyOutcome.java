package com.utn.socialnotifications.bienestar.engine;

/**
 * Outcome of the lives and constancy component.
 *
 * @param component published component, with the combined note.
 * @param livesNote lives sub-note; null when unknown.
 * @param constancyNote constancy sub-note; null when there is no valid week.
 */
public record LivesConstancyOutcome(ComponentResult component, Double livesNote, Double constancyNote) {
}
