package ar.edu.utn.frc.tup.p4.community.posts.dtos;

import ar.edu.utn.frc.tup.p4.community.posts.domain.ContentFormat;
import ar.edu.utn.frc.tup.p4.community.shared.validation.NoNulCharacters;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Request payload for commenting a post or an answer.
 *
 * @param contentText text of the comment, written in {@code contentFormat}
 * @param contentFormat MARKDOWN, the only format of a comment
 */
public record CreateCommentRequest(
        @NotBlank(message = "content_text must not be blank")
        @Size(max = MAX_CONTENT_LENGTH, message = "content_text must not exceed 1000 characters")
        @NoNulCharacters
        @JsonProperty("content_text")
        String contentText,

        @Pattern(regexp = ContentFormat.COMMENT_PATTERN, message = "content_format must be MARKDOWN")
        @JsonProperty("content_format")
        String contentFormat
) {
    /** Maximum allowed characters of a comment. */
    public static final int MAX_CONTENT_LENGTH = 1000;

    /** Compact constructor setting the default format. */
    public CreateCommentRequest {
        if (contentFormat == null) {
            contentFormat = ContentFormat.MARKDOWN.name();
        }
    }

    /**
     * Convenience constructor for a Markdown comment.
     *
     * @param pContentText Markdown source
     */
    public CreateCommentRequest(final String pContentText) {
        this(pContentText, null);
    }
}
