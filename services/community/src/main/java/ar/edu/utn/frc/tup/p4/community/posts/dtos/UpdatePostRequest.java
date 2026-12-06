package ar.edu.utn.frc.tup.p4.community.posts.dtos;

import ar.edu.utn.frc.tup.p4.community.posts.domain.ContentFormat;
import ar.edu.utn.frc.tup.p4.community.shared.validation.NoNulCharacters;
import ar.edu.utn.frc.tup.p4.community.posts.validation.ValidTagName;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * Request payload for partial modification of a community post.
 *
 * @param title optional updated title of the post
 * @param tags optional updated tags list (at most 5 items)
 * @param contentMarkdown optional updated content, written in the format of the post
 * @param reason optional explanation, mandatory when editing third-party posts
 * @param contentFormat optional MARKDOWN or HTML; needs content_markdown, absent keeps the stored one
 */
@SuppressWarnings("PMD.CommentSize")
public record UpdatePostRequest(
        @Size(min = MIN_TITLE_LENGTH, max = MAX_TITLE_LENGTH,
                message = "title must contain between 10 and 255 characters")
        @Pattern(regexp = "(?sU)(?=.*\\S)[^\\x00]*",
                message = "title must contain non-whitespace content and no NUL characters")
        @JsonProperty("title")
        String title,

        @Size(max = MAX_TAGS_COUNT, message = "tags must contain at most 5 items")
        @JsonProperty("tags")
        List<@ValidTagName String> tags,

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
    /** Minimum allowed characters for post title. */
    public static final int MIN_TITLE_LENGTH = 10;

    /** Maximum allowed characters for post title. */
    public static final int MAX_TITLE_LENGTH = 255;

    /** Minimum allowed tags when tag list is provided. */
    public static final int MIN_TAGS_COUNT = 0;

    /** Maximum allowed tags when tag list is provided. */
    public static final int MAX_TAGS_COUNT = 5;

    /** Maximum allowed characters for post markdown content. */
    public static final int MAX_CONTENT_LENGTH = 30000;

    /** Maximum allowed characters for moderation reason. */
    public static final int MAX_REASON_LENGTH = 500;

    /**
     * Convenience constructor without moderation reason (for author self-edits).
     *
     * @param pTitle updated title
     * @param pTags updated tags list
     * @param pContentMarkdown updated content
     */
    public UpdatePostRequest(final String pTitle, final List<String> pTags, final String pContentMarkdown) {
        this(pTitle, pTags, pContentMarkdown, null, null);
    }

    /**
     * Convenience constructor that keeps the stored content format.
     *
     * @param pTitle updated title
     * @param pTags updated tags list
     * @param pContentMarkdown updated content
     * @param pReason moderation reason
     */
    public UpdatePostRequest(final String pTitle, final List<String> pTags, final String pContentMarkdown,
                             final String pReason) {
        this(pTitle, pTags, pContentMarkdown, pReason, null);
    }
}
