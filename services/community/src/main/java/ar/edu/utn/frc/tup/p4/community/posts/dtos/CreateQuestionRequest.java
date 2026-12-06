package ar.edu.utn.frc.tup.p4.community.posts.dtos;

import ar.edu.utn.frc.tup.p4.community.posts.domain.ContentFormat;
import ar.edu.utn.frc.tup.p4.community.posts.validation.ValidTagName;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * User-editable question fields; identity and cohort are resolved server-side.
 * @param title question title
 * @param contentMarkdown unrendered source, written in {@code contentFormat}
 * @param tags raw tag proposals, optional up to 5 items
 * @param postType QUESTION or CHALLENGE_RESOLUTION
 * @param challengeId target challenge if CHALLENGE_RESOLUTION
 * @param contentFormat MARKDOWN (default when omitted) or HTML
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@SuppressWarnings("PMD.CommentSize")
public record CreateQuestionRequest(
        @NotNull @Size(min = CreateQuestionRequest.MIN_TITLE_LENGTH, max = CreateQuestionRequest.MAX_TITLE_LENGTH)
        @Pattern(regexp = "(?sU)(?=.*\\S)[^\\x00]*",
                message = "must contain non-whitespace content and no NUL characters") String title,
        @JsonProperty("content_markdown") @NotNull @Size(max = CreateQuestionRequest.MAX_BODY_LENGTH)
        @Pattern(regexp = "(?sU)(?=.*\\S)[^\\x00]*",
                message = "must contain non-whitespace content and no NUL characters") String contentMarkdown,
        @Size(max = CreateQuestionRequest.MAX_TAGS, message = "tags must contain at most 5 items")
        List<@ValidTagName String> tags,
        @JsonProperty("post_type") @NotNull @Pattern(regexp = "QUESTION|CHALLENGE_RESOLUTION") String postType,
        @JsonProperty("challenge_id") java.util.UUID challengeId,
        @JsonProperty("content_format")
        @Pattern(regexp = ContentFormat.POST_PATTERN, message = "content_format must be MARKDOWN or HTML")
        String contentFormat) {

    /** Minimum question title length. */
    private static final int MIN_TITLE_LENGTH = 10;

    /** Maximum question title length. */
    private static final int MAX_TITLE_LENGTH = 255;

    /** Maximum Markdown source length. */
    private static final int MAX_BODY_LENGTH = 30000;

    /** Maximum raw tag count, before canonical deduplication. */
    private static final int MAX_TAGS = 5;

    /** Compact constructor ensuring tags is never null and the format is set. */
    public CreateQuestionRequest {
        if (tags == null) {
            tags = List.of();
        }
        if (contentFormat == null) {
            contentFormat = ContentFormat.MARKDOWN.name();
        }
    }

    /**
     * Convenience constructor for a Markdown question.
     *
     * @param pTitle question title
     * @param pContentMarkdown Markdown source
     * @param pTags raw tag proposals
     * @param pPostType QUESTION or CHALLENGE_RESOLUTION
     * @param pChallengeId target challenge if CHALLENGE_RESOLUTION
     */
    public CreateQuestionRequest(final String pTitle, final String pContentMarkdown, final List<String> pTags,
            final String pPostType, final java.util.UUID pChallengeId) {
        this(pTitle, pContentMarkdown, pTags, pPostType, pChallengeId, null);
    }
}
