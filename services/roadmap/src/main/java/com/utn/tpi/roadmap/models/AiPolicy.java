package com.utn.tpi.roadmap.models;

/**
 * Effective AI policy of a node, ordered from the most to the least restrictive.
 * The wire value is the enum name.
 */
public enum AiPolicy {
    /** No AI at all. */
    NONE,
    /** Socratic tutor. */
    SOCRATIC_TUTOR,
    /** Agent in Ask mode (code answers). */
    ASSISTED,
    /** Agent that edits files. */
    AGENT;

    /** Wire value of {@link #NONE}, usable in annotations. */
    public static final String NONE_WIRE = "NONE";

    /**
     * Node rule of contract 01; an inheriting node resolves nothing here.
     * @param usesAi node flag; {@code null} inherits
     * @param aiMode how the AI helps, or {@code null}
     * @param agentLevel agent level, or {@code null}
     * @param aiAllowed the effective {@code ai_allowed}
     * @return the node override; NONE if denied or off; null if inheriting
     */
    public static AiPolicy resolve(Boolean usesAi, AiMode aiMode, AgentLevel agentLevel, boolean aiAllowed) {
        if (!aiAllowed || Boolean.FALSE.equals(usesAi)) {
            return NONE;
        }
        if (usesAi == null) {
            return null;
        }
        if (aiMode == AiMode.AGENT) {
            return agentLevel == AgentLevel.AGENTIC ? AGENT : ASSISTED;
        }
        return SOCRATIC_TUTOR;
    }
}
