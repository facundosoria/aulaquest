package ar.edu.utn.frc.tup.p4.community.forums.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.UUID;

/**
 * Complete new order of the forums of a cohort, archived ones included.
 *
 * @param forumIds every forum id of the cohort, in display order
 */
public record ReorderForumsRequest(
        @NotNull(message = "forum_ids is required")
        @NotEmpty(message = "forum_ids must contain at least one forum id")
        @JsonProperty("forum_ids")
        List<@NotNull(message = "forum_ids must not contain null elements") UUID> forumIds
) {
}
