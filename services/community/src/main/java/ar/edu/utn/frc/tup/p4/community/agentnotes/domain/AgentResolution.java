package ar.edu.utn.frc.tup.p4.community.agentnotes.domain;

import java.util.UUID;

/**
 * What llm-service answered for one agent note, read from
 * {@code AGENT_MENTION_RESOLVED}.
 *
 * @param requestId note the answer belongs to
 * @param cohortId cohort the answer was produced for
 * @param status note status the answer moves the note to
 * @param replyText markdown written by the agent, or null
 * @param citationsJson sources of the reply as a JSON array, or null
 */
// The record docs (one @param per component) exceed the PMD comment size limit.
@SuppressWarnings("PMD.CommentSize")
public record AgentResolution(
        UUID requestId,
        UUID cohortId,
        AgentNoteStatus status,
        String replyText,
        String citationsJson) {
}
