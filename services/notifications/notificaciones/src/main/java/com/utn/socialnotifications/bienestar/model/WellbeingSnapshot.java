package com.utn.socialnotifications.bienestar.model;

import java.time.Instant;
import java.util.Objects;

/**
 * Immutable result of one wellbeing calculation, ready to replace the running row.
 *
 * @param score final score, zero to one hundred.
 * @param state resulting emotion state.
 * @param components JSON array with the effective note and weight of every component.
 * @param weakestComponent lowest component key; null when the student is balanced.
 * @param messageKey template key chosen for the profile message; null when there is none yet.
 * @param messageText resolved message text; null when there is none yet.
 * @param configVersion version of the configuration used by the calculation.
 * @param templateVersion version of the message template used; null when no message was chosen.
 * @param calculatedAt moment of the calculation.
 */
@SuppressWarnings("PMD.CommentSize")
public record WellbeingSnapshot(
        int score,
        WellbeingState state,
        String components,
        String weakestComponent,
        String messageKey,
        String messageText,
        long configVersion,
        Integer templateVersion,
        Instant calculatedAt) {

    /**
     * Validates the snapshot.
     *
     * @param score final score.
     * @param state resulting state.
     * @param components component JSON.
     * @param weakestComponent weakest component key.
     * @param messageKey chosen template key.
     * @param messageText resolved message text.
     * @param configVersion configuration version.
     * @param templateVersion template version.
     * @param calculatedAt calculation moment.
     */
    public WellbeingSnapshot {
        Objects.requireNonNull(state, "state must not be null");
        Objects.requireNonNull(components, "components must not be null");
        Objects.requireNonNull(calculatedAt, "calculatedAt must not be null");
    }
}
