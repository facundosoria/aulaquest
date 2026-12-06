package ar.edu.utn.frc.tup.p4.community.moderation.dtos;

import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.AssignModeratorRequest;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ModerationAction;
import ar.edu.utn.frc.tup.p4.community.moderation.validation.ReasonWhenRequired;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/**
 * Request payload applying a moderation action to a post, an answer or a
 * comment. The reason feeds the audit log and the notification sent to the
 * author: it is mandatory for HIDE, DUPLICATE, CLOSE and LOCK, and optional for
 * the reversible actions, which record {@link #NO_REASON} when it is missing.
 *
 * @param action action to apply: HIDE, RESTORE, DUPLICATE, FEATURE, CLOSE, REOPEN, LOCK or UNLOCK
 * @param reason justification shown to the content author; optional when the action does not require it
 * @param reportId report the action closes as RESOLVED, or null
 * @param canonicalPostId original question, mandatory for {@code DUPLICATE}
 */
// The record docs (one @param per component) exceed the PMD comment size limit.
@SuppressWarnings("PMD.CommentSize")
@ReasonWhenRequired
public record ModerationActionRequest(
        @NotNull(message = "action must not be null")
        @JsonProperty("action")
        ModerationAction action,

        @Size(max = ModerationActionRequest.MAX_REASON_LENGTH,
                message = "reason must contain at most 500 characters")
        @Pattern(regexp = AssignModeratorRequest.NO_NUL_PATTERN, message = "reason must not contain NUL characters")
        @JsonProperty("reason")
        String reason,

        @JsonProperty("report_id")
        UUID reportId,

        @JsonProperty("canonical_post_id")
        UUID canonicalPostId
) {

    /** Longest accepted moderation reason. */
    public static final int MAX_REASON_LENGTH = 500;

    /** Reason recorded for a reversible action sent without one. */
    public static final String NO_REASON = "Sin motivo";

    /**
     * @return the reason as written, stripped, or {@link #NO_REASON} when it was left out
     */
    public String reasonOrDefault() {
        return reason == null || reason.isBlank() ? NO_REASON : reason.strip();
    }
}
