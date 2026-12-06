package ar.edu.utn.frc.tup.p4.community.posts.dtos;

import ar.edu.utn.frc.tup.p4.community.posts.domain.ContentFormat;
import ar.edu.utn.frc.tup.p4.community.shared.validation.NoNulCharacters;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Request payload for updating an existing answer.
 *
 * @param contentMarkdown content of the answer, written in {@code contentFormat}
 * @param reason optional explanation, mandatory when editing third-party answers
 * @param contentFormat optional MARKDOWN or HTML; absent keeps the stored one
 */
public record UpdateAnswerRequest(
        @NotBlank(message = "content_markdown must not be blank")
        @Size(max = MAX_CONTENT_LENGTH, message = "content_markdown must not exceed 30000 characters")
        @NoNulCharacters
        @JsonProperty("content_markdown")
        String contentMarkdown,

        @Size(max = MAX_REASON_LENGTH, message = "reason must not exceed 500 characters")
        @NoNulCharacters
        @JsonProperty("reason")
        String reason,

        @Pattern(regexp = ContentFormat.POST_PATTERN, message = "content_format must be MARKDOWN or HTML")
        @JsonProperty("content_format")
        String contentFormat
) {
    /** Maximum allowed characters for answer markdown content. */
    public static final int MAX_CONTENT_LENGTH = 30000;

    /** Maximum allowed characters for moderation reason. */
    public static final int MAX_REASON_LENGTH = 500;

    /**
     * Convenience constructor without moderation reason (for author self-edits).
     *
     * @param pContentMarkdown updated content
     */
    public UpdateAnswerRequest(final String pContentMarkdown) {
        this(pContentMarkdown, null, null);
    }

    /**
     * Convenience constructor that keeps the stored content format.
     *
     * @param pContentMarkdown updated content
     * @param pReason moderation reason
     */
    public UpdateAnswerRequest(final String pContentMarkdown, final String pReason) {
        this(pContentMarkdown, pReason, null);
    }
}
