package ar.edu.utn.frc.tup.p4.community.forums.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

/**
 * Fields a teacher or admin provides to create a forum.
 *
 * @param title required title, 1 to 150 characters
 * @param description optional, up to 400 characters; blank is stored as null
 * @param displayOrder optional non-negative position, appended when absent
 */
public record CreateForumRequest(
        @NotNull(message = "title is required")
        @Size(min = CreateForumRequest.MIN_TITLE_LENGTH, max = CreateForumRequest.MAX_TITLE_LENGTH,
                message = "title must contain between 1 and 150 characters")
        @Pattern(regexp = CreateForumRequest.TITLE_PATTERN, message = CreateForumRequest.TITLE_MESSAGE)
        String title,
        @Size(max = CreateForumRequest.MAX_DESCRIPTION_LENGTH, message = CreateForumRequest.DESCRIPTION_LENGTH_MESSAGE)
        @Pattern(regexp = CreateForumRequest.DESCRIPTION_PATTERN, message = CreateForumRequest.DESCRIPTION_MESSAGE)
        String description,
        @PositiveOrZero(message = "display_order must be greater than or equal to 0")
        @JsonProperty("display_order")
        Integer displayOrder
) {

    /** Minimum title length. */
    public static final int MIN_TITLE_LENGTH = 1;

    /** Maximum title length, the VARCHAR(150) of forums.title. */
    public static final int MAX_TITLE_LENGTH = 150;

    /** Maximum description length, as in the front-end form; not a column limit. */
    public static final int MAX_DESCRIPTION_LENGTH = 400;

    /** Validation message of {@link #MAX_DESCRIPTION_LENGTH}. */
    public static final String DESCRIPTION_LENGTH_MESSAGE = "description must contain at most 400 characters";

    /** Some non-whitespace content and no NUL, which PostgreSQL rejects. */
    public static final String TITLE_PATTERN = "(?sU)(?=.*\\S)[^\\x00]*";

    /** Validation message of {@link #TITLE_PATTERN}. */
    public static final String TITLE_MESSAGE = "title must contain non-whitespace content and no NUL characters";

    /** No NUL characters, which PostgreSQL rejects in TEXT columns. */
    public static final String DESCRIPTION_PATTERN = "[^\\x00]*";

    /** Validation message of {@link #DESCRIPTION_PATTERN}. */
    public static final String DESCRIPTION_MESSAGE = "description must not contain NUL characters";
}
