package ar.edu.utn.frc.tup.p4.community.agentnotes.domain;

/**
 * Kind of forum message that mentioned the agent, with the context type
 * llm-service expects for it.
 */
public enum AgentNoteTrigger {

    /** The question itself. */
    POST("FORUM_POST"),

    /** An answer to the question. */
    ANSWER("FORUM_ANSWER"),

    /** A comment on the question or on an answer. */
    COMMENT("FORUM_COMMENT");

    /** Value of {@code context_type} on the wire. */
    private final String wireContextType;

    AgentNoteTrigger(final String pWireContextType) {
        this.wireContextType = pWireContextType;
    }

    /**
     * Returns the {@code context_type} sent in {@code COMMUNITY_AGENT_MENTIONED}.
     *
     * @return FORUM_POST, FORUM_ANSWER or FORUM_COMMENT
     */
    public String contextType() {
        return wireContextType;
    }
}
