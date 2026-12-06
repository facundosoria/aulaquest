package ar.edu.utn.frc.tup.p4.shared.integration.market.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import java.util.UUID;

/**
 * Accounting answer to a reservation release.
 *
 * @param attemptId attempt whose reservation was asked to be released
 * @param releasedLifeHold whether a pending life hold was released
 * @param releasedItemInstanceIds items returned to their previous equipment row
 * @param alreadyReleased true when nothing was released because the attempt had no pending
 *     reservation, the round was not the open one, or the key was already processed
 * @param reservationGeneration round echoed from the request
 */
@SuppressWarnings("PMD.CommentSize")
public record ChallengeReservationReleaseResponse(
        @JsonProperty("attempt_id")
        UUID attemptId,

        @JsonProperty("released_life_hold")
        boolean releasedLifeHold,

        @JsonProperty("released_item_instance_ids")
        List<UUID> releasedItemInstanceIds,

        @JsonProperty("already_released")
        boolean alreadyReleased,

        @JsonProperty("reservation_generation")
        int reservationGeneration) {
}
