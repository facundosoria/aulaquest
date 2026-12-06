package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * Item rules a student's attempt would follow, read before it opens (#489): the same rules the
 * reservation applies, so the client can list exactly the items Accounting would reserve.
 *
 * @param itemsAllowed whether any item enters the attempt
 * @param allowedItemEffects Accounting effect codes that may enter; empty means every effect
 *     when items are allowed, and none when they are not
 * @param maxItemsPerAttempt maximum number of items, or null for no limit
 * @param exam whether the attempt opens as an exam
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Item rules the attempt would follow, read before opening it")
public record ChallengeItemPolicyResponse(
        @Schema(description = "Whether any item enters the attempt")
        @JsonProperty("items_allowed")
        boolean itemsAllowed,

        @Schema(description = "Accounting effect codes that may enter; empty means every effect when items "
                + "are allowed")
        @JsonProperty("allowed_item_effects")
        List<String> allowedItemEffects,

        @Schema(description = "Maximum number of items per attempt, or null for no limit")
        @JsonProperty("max_items_per_attempt")
        Integer maxItemsPerAttempt,

        @Schema(description = "Whether the attempt opens as an exam")
        boolean exam) {
}
