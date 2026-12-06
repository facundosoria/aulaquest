package ar.edu.utn.frc.tup.p4.shared.integration.market.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import java.util.UUID;

/**
 * Accounting reservation request for one attempt.
 *
 * @param studentId student requesting the reservation
 * @param challengeId Motor attempt ID used as the Accounting challenge identity
 * @param challengeType Accounting attempt type
 * @param contentType Motor challenge type
 * @param lifeAtStake true when this attempt is the student's last allowed and a life will be
 *     settled on closure; false when retries remain and no life will be settled
 * @param itemFilter item selection rules from the pinned challenge version
 * @param isExam the decided exam flag: true only for an exam attempt
 * @param pinnedItemInstanceIds exact item instances to reserve, empty for none, or null for the
 *     legacy policy-only selection
 * @param reservationGeneration monotonic round of this attempt, required when the request pins
 *     items and null on the legacy path
 */
@SuppressWarnings("PMD.CommentSize")
public record ChallengeReservationRequest(
        @JsonProperty("student_id")
        String studentId,

        @JsonProperty("challenge_id")
        String challengeId,

        @JsonProperty("challenge_type")
        String challengeType,

        @JsonProperty("content_type")
        String contentType,

        @JsonProperty("life_at_stake")
        boolean lifeAtStake,

        @JsonProperty("item_filter")
        ItemFilter itemFilter,

        @JsonProperty("is_exam")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Boolean isExam,

        @JsonProperty("pinned_item_instance_ids")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        List<UUID> pinnedItemInstanceIds,

        @JsonProperty("reservation_generation")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Integer reservationGeneration) {
}
