package ar.edu.utn.frc.tup.p4.tutor.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

import java.util.Locale;

/**
 * Outcome returned by the LLM tutor interaction endpoint.
 */
public enum TutorState {
    /** A tutor answer was produced. */
    COMPLETED,
    /** Reserved by LLM for future streaming moderation. */
    BLOCKED,
    /** The tutor could not answer and the UI should degrade gracefully. */
    UNAVAILABLE;

    /**
     * Parses the lower-case wire value used by llm-service.
     * @param value wire value
     * @return matching state
     */
    @JsonCreator
    public static TutorState fromWire(String value) {
        return value == null ? null : valueOf(value.toUpperCase(Locale.ROOT));
    }

    /**
     * Serializes the public API with the same values as llm-service.
     * @return lower-case wire value
     */
    @JsonValue
    public String toWire() {
        return name().toLowerCase(Locale.ROOT);
    }
}
