package ar.edu.utn.frc.tup.p4.assistant.application;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * What an attempt has used of its assistant usage budget, as every wire object {@code ai_budget} carries it. A
 * {@code turns_max} of null means turns are unlimited. Steps are a metric only and have no cap.
 *
 * @param turnsUsed student turns used
 * @param turnsMax most student turns, or null for unlimited
 * @param stepsUsed assistant steps used
 */
@SuppressWarnings("PMD.CommentSize")
public record AiBudget(
        @JsonProperty("turns_used") int turnsUsed,
        @JsonProperty("turns_max") Integer turnsMax,
        @JsonProperty("steps_used") int stepsUsed) {
}
