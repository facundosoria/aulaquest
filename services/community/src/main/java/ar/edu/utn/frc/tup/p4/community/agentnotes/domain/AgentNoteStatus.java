package ar.edu.utn.frc.tup.p4.community.agentnotes.domain;

/**
 * Lifecycle of an agent note and its mapping from the {@code status} of
 * {@code AGENT_MENTION_RESOLVED}.
 */
public enum AgentNoteStatus {

    /** Waiting for llm-service. */
    PENDING,

    /** Answered, or abstained for lack of sources. */
    READY,

    /** The agent could not answer this. */
    BLOCKED,

    /** The agent is off for the course, or the course has no AI. */
    DISCARDED,

    /** A quota or the loop protection stopped the agent. */
    LIMITED,

    /** llm-service failed. */
    FAILED;

    /**
     * Maps the status reported by llm-service to the note status.
     *
     * @param resolution value of {@code status} in AGENT_MENTION_RESOLVED
     * @return the status the note moves to
     * @throws IllegalArgumentException when the value is unknown
     */
    public static AgentNoteStatus fromResolution(final String resolution) {
        if (resolution == null) {
            throw new IllegalArgumentException("AGENT_MENTION_RESOLVED without status");
        }
        return switch (resolution) {
            case "ANSWERED", "NO_SOURCE" -> READY;
            case "BLOCKED" -> BLOCKED;
            case "DISCARDED" -> DISCARDED;
            case "QUOTA_EXCEEDED", "LOOP_SUSPECTED" -> LIMITED;
            case "FAILED" -> FAILED;
            default -> throw new IllegalArgumentException("AGENT_MENTION_RESOLVED with unknown status " + resolution);
        };
    }

    /**
     * Tells whether the reply text of the event is kept for this status.
     *
     * @return true only for READY
     */
    public boolean keepsReply() {
        return this == READY;
    }
}
