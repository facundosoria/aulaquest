package ar.edu.utn.frc.tup.p4.shared.domain.enums;

import java.util.Locale;

/**
 * AI assistance level an attempt follows. The declaration order is the policy order:
 * {@code NONE < SOCRATIC_TUTOR < ASSISTED < AGENT}.
 */
@SuppressWarnings("PMD.CommentSize")
public enum AiPolicy {
    /** No AI help. */
    NONE,
    /** Socratic tutor that never writes the solution. */
    SOCRATIC_TUTOR,
    /** Copilot "Ask": answers with code but edits nothing. */
    ASSISTED,
    /** Copilot "Agent": edits files in the workspace. */
    AGENT;

    /** Parses a wire value, failing closed.
     * @param value wire value, possibly null or unknown
     * @return the policy, or {@link #NONE} when the value is absent or unknown
     */
    public static AiPolicy parseOrNone(String value) {
        if (value == null) {
            return NONE;
        }
        try {
            return valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException unknown) {
            return NONE;
        }
    }

    /** Node policy a gate reports, tolerating a gate that predates {@code ai_policy}.
     * @param reportedPolicy {@code ai_policy} as the gate sent it, or null or blank when absent
     * @param aiAllowed {@code ai_allowed} as the gate sent it, or null when absent
     * @return the parsed policy (unknown fails closed to NONE); without {@code ai_policy}, NONE when the gate
     *     says the node does not allow AI and null otherwise, which means the node inherits the tutor mode of
     *     the challenge
     */
    public static AiPolicy reported(String reportedPolicy, Boolean aiAllowed) {
        if (reportedPolicy != null && !reportedPolicy.isBlank()) {
            return parseOrNone(reportedPolicy);
        }
        return Boolean.FALSE.equals(aiAllowed) ? NONE : null;
    }
}
