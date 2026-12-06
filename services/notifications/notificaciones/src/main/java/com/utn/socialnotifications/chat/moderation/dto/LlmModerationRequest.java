package com.utn.socialnotifications.chat.moderation.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/**
 * Request body for {@code POST /api/llm/moderation/v1/decisions}.
 *
 * <p>All wire names follow {@code snake_case} as required by the platform
 * contract. Jackson serialises them with
 * {@code spring.jackson.property-naming-strategy=SNAKE_CASE}; the explicit
 * {@code @JsonProperty} annotations are kept as documentation and safeguard.
 *
 * @param idempotencyKey equals the chat {@code message_id}. Same key with
 *     the same candidate returns the cached decision without calling the
 *     provider again.
 * @param courseCohortId partition key of the platform. Omitted only for
 *     staff 1:1 chats that have no course.
 * @param senderId pseudonymous id of the message emitter.
 * @param candidate the raw message text as the student typed it (max 4096).
 * @param context up to 3 surrounding messages for contextual evaluation.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@SuppressWarnings("PMD.CommentSize")
public record LlmModerationRequest(
        @JsonProperty("idempotency_key") String idempotencyKey,
        @JsonProperty("course_cohort_id") String courseCohortId,
        @JsonProperty("sender_id") String senderId,
        @JsonProperty("candidate") String candidate,
        @JsonProperty("context") List<LlmContextItem> context
) {

    /**
     * A single message in the context window surrounding the candidate.
     *
     * @param position relative position: {@code -2}, {@code -1} or {@code 1}.
     * @param senderId pseudonymous id of the sender of this context message.
     * @param text the message text (max 512 chars).
     */
    public record LlmContextItem(
            @JsonProperty("position") int position,
            @JsonProperty("sender_id") String senderId,
            @JsonProperty("text") String text
    ) {
    }
}
