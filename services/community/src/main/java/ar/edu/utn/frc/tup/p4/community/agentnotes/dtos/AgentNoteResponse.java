package ar.edu.utn.frc.tup.p4.community.agentnotes.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Agent note shown in a thread. It is not an answer: it has no score, vote
 * or acceptance.
 *
 * @param id note identifier
 * @param triggerType POST, ANSWER or COMMENT
 * @param triggerId message that mentioned the agent
 * @param answerId answer that mentioned or holds the comment, or null
 * @param commentId comment that mentioned, or null
 * @param status PENDING, READY, BLOCKED, DISCARDED, LIMITED or FAILED
 * @param contentMarkdown reply of the agent, or null when masked or not answered
 * @param citations sources of the reply
 * @param agent how the agent signs the note
 * @param isHidden whether the note, or the message that called it, is hidden
 * @param rateLimited whether the note is LIMITED because the user hit the per-thread rate limit
 *                    (no reply is coming); false for any other note, including a LIMITED one decided by the agent
 * @param createdAt creation timestamp
 */
// The record docs (one @param per component) exceed the PMD comment size limit.
@SuppressWarnings("PMD.CommentSize")
public record AgentNoteResponse(
        @JsonProperty("id")
        UUID id,
        @JsonProperty("trigger_type")
        String triggerType,
        @JsonProperty("trigger_id")
        UUID triggerId,
        @JsonProperty("answer_id")
        UUID answerId,
        @JsonProperty("comment_id")
        UUID commentId,
        @JsonProperty("status")
        String status,
        @JsonProperty("content_markdown")
        String contentMarkdown,
        @JsonProperty("citations")
        List<AgentNoteCitationResponse> citations,
        @JsonProperty("agent")
        AgentNoteAuthorResponse agent,
        @JsonProperty("is_hidden")
        boolean isHidden,
        @JsonProperty("rate_limited")
        boolean rateLimited,
        @JsonProperty("created_at")
        Instant createdAt) {
}
