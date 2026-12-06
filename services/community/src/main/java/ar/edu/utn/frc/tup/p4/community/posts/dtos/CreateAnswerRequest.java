package ar.edu.utn.frc.tup.p4.community.posts.dtos;

import ar.edu.utn.frc.tup.p4.community.posts.domain.ContentFormat;
import ar.edu.utn.frc.tup.p4.community.shared.validation.NoNulCharacters;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Request payload for submitting an answer to a post.
 *
 * @param contentMarkdown content of the answer, written in {@code contentFormat}
 * @param contentFormat MARKDOWN (default when omitted) or HTML
 */
public record CreateAnswerRequest(
        @NotBlank(message = "content_markdown must not be blank")
        @Size(max = MAX_CONTENT_LENGTH, message = "content_markdown must not exceed 30000 characters")
        @NoNulCharacters
        @JsonProperty("content_markdown")
        String contentMarkdown,

        @Pattern(regexp = ContentFormat.POST_PATTERN, message = "content_format must be MARKDOWN or HTML")
        @JsonProperty("content_format")
        String contentFormat
) {
    /** Maximum allowed characters for answer markdown content. */
    public static final int MAX_CONTENT_LENGTH = 30000;

    /** Compact constructor setting the default format. */
    public CreateAnswerRequest {
        if (contentFormat == null) {
            contentFormat = ContentFormat.MARKDOWN.name();
        }
    }

    /**
     * Convenience constructor for a Markdown answer.
     *
     * @param pContentMarkdown Markdown source
     */
    public CreateAnswerRequest(final String pContentMarkdown) {
        this(pContentMarkdown, null);
    }
}
