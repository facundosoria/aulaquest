package ar.edu.utn.frc.tup.p4.assessment.session.domain;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;

import java.util.Locale;
import java.util.Optional;

/**
 * Effective AI policy frozen in the attempt (CON-403, CON-404). The declaration order is the policy
 * order: {@code NONE < SOCRATIC_TUTOR < ASSISTED < AGENT}, so a higher ordinal grants more assistance.
 * An unknown value always fails closed to {@link #NONE}.
 */
@SuppressWarnings("PMD.CommentSize")
public enum AiPolicy {

    /** AI assistance is disabled for the attempt; no AI surface at all. */
    NONE,

    /** AI runs as a Socratic tutor: hints only, no code answers, no tools. */
    SOCRATIC_TUTOR,

    /** Copilot "Ask": code answers are allowed, no tools that write or run. */
    ASSISTED,

    /** Copilot "Agent": the assistant may edit files and run the allowed commands. */
    AGENT;

    /**
     * Parses a wire value.
     * @param raw the wire value, possibly null or blank
     * @return the policy, or empty when the value is absent or not one of the four known names
     */
    public static Optional<AiPolicy> parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(valueOf(raw.trim().toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException unknown) {
            return Optional.empty();
        }
    }

    /**
     * Resolves the effective policy of an attempt opening (contract 04): an absent value derives
     * from {@code llm_allowed} (the behaviour before the policy existed), an unknown value fails closed,
     * and the result is always capped to {@link #NONE} when the LLM is not allowed.
     * @param raw the {@code ai_policy} wire value, null when the Engine did not send it
     * @param llmAllowed the effective {@code llm_allowed} of the attempt
     * @return the effective policy, never null
     */
    public static AiPolicy effective(String raw, boolean llmAllowed) {
        if (!llmAllowed) {
            return NONE;
        }
        if (raw == null) {
            return SOCRATIC_TUTOR;
        }
        return parse(raw).orElse(NONE);
    }

    /**
     * Resolves the policy of a stored attempt from its snapshot. A row without a snapshot (an in-memory
     * entity) derives from {@code llm_allowed}; a snapshot is capped to {@link #NONE} when the attempt
     * does not allow the LLM.
     * @param attempt the attempt, possibly null
     * @return the policy, {@link #NONE} for a null attempt
     */
    public static AiPolicy fromAttempt(AttemptEntity attempt) {
        if (attempt == null) {
            return NONE;
        }
        return effective(attempt.getAiPolicy(), attempt.isLlmAllowed());
    }

    /**
     * Resolves the policy of the attempt as the wire name delivered to the desktop app.
     * @param attempt the attempt
     * @return the policy name
     */
    public static String of(AttemptEntity attempt) {
        return fromAttempt(attempt).name();
    }

    /**
     * Tells whether this policy grants at least the assistance of another one.
     * @param other the policy to compare with
     * @return true when this policy is the same or higher in the policy order
     */
    public boolean atLeast(AiPolicy other) {
        return compareTo(other) >= 0;
    }

    /**
     * Lowers this policy to a ceiling.
     * @param ceiling the highest policy allowed
     * @return the lower of the two
     */
    public AiPolicy cappedAt(AiPolicy ceiling) {
        return atLeast(ceiling) ? ceiling : this;
    }
}
