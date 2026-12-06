package ar.edu.utn.frc.tup.p4.community.forums.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

/**
 * Partial forum update: an absent or null field keeps its current value.
 * A blank description clears it.
 *
 * @param title new title, 1 to 150 characters
 * @param description new description, at most 400 characters, blank to clear
 * @param displayOrder new non-negative position
 * @param isArchived true archives the forum (read-only for participation), false restores it
 */
// Record component docs (one @param each) exceed the PMD comment size limit.
@SuppressWarnings("PMD.CommentSize")
public record UpdateForumRequest(
        @Size(min = CreateForumRequest.MIN_TITLE_LENGTH, max = CreateForumRequest.MAX_TITLE_LENGTH,
                message = "title must contain between 1 and 150 characters")
        @Pattern(regexp = CreateForumRequest.TITLE_PATTERN, message = CreateForumRequest.TITLE_MESSAGE)
        String title,
        @Size(max = CreateForumRequest.MAX_DESCRIPTION_LENGTH, message = CreateForumRequest.DESCRIPTION_LENGTH_MESSAGE)
        @Pattern(regexp = CreateForumRequest.DESCRIPTION_PATTERN, message = CreateForumRequest.DESCRIPTION_MESSAGE)
        String description,
        @PositiveOrZero(message = "display_order must be greater than or equal to 0")
        @JsonProperty("display_order")
        Integer displayOrder,
        @JsonProperty("is_archived")
        Boolean isArchived
) {
}
