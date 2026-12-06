package ar.edu.utn.frc.tup.p4.tutor.domain;

/**
 * @param message the tutor-facing text of the provider response
 * @param state interaction outcome
 * @param conversationId the LLM conversation id
 * @param origin optional origin for teacher evidence
 * @param incidentReason optional reason for teacher evidence
 * @param usage tokens spent on the turn, null when none reported
 */
public record TutorMessage(String message, TutorState state, String conversationId,
        String origin, String incidentReason, Usage usage) {
    /**
     * Tokens spent by the model on one turn, as the LLM service reported them.
     * @param promptTokens tokens sent to the model
     * @param completionTokens tokens the model produced
     */
    public record Usage(long promptTokens, long completionTokens) {
    }

    /**
     * Creates a response without token usage.
     * @param providerMessage provider text
     * @param providerState provider state
     * @param providerConversationId provider conversation
     * @param providerOrigin optional origin
     * @param providerIncidentReason optional incident reason
     */
    public TutorMessage(String providerMessage, TutorState providerState, String providerConversationId,
            String providerOrigin, String providerIncidentReason) {
        this(providerMessage, providerState, providerConversationId, providerOrigin, providerIncidentReason, null);
    }

    /**
     * Creates a response from providers using the minimum contract.
     * @param providerMessage provider text
     * @param providerState provider state
     * @param providerConversationId provider conversation
     */
    public TutorMessage(String providerMessage, TutorState providerState, String providerConversationId) {
        this(providerMessage, providerState, providerConversationId, null, null);
    }
}
