package ar.edu.utn.frc.tup.p4.shared.integration.market.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/**
 * Accounting reservation response for one attempt. Accounting releases or settles the hold
 * from the closure event, so the response carries no expiration (tpi-accounting#101).
 *
 * @param lifeHoldId Accounting hold identity
 * @param studentId student echoed by Accounting
 * @param courseId course echoed by Accounting
 * @param challengeId Motor attempt ID echoed by Accounting
 * @param reservedItems reserved item instances
 * @param pinnedSelectionApplied true when the request carried pinned IDs and Accounting reserved
 *     exactly that set; false/absent for the legacy path or an inexact answer
 * @param reservationGeneration round echoed by Accounting, null on the legacy path
 */
@SuppressWarnings("PMD.CommentSize")
public record ChallengeReservationResponse(
        @JsonProperty("life_hold_id")
        String lifeHoldId,

        @JsonProperty("student_id")
        String studentId,

        @JsonProperty("course_id")
        String courseId,

        @JsonProperty("challenge_id")
        String challengeId,

        @JsonProperty("reserved_items")
        List<ReservedItem> reservedItems,

        @JsonProperty("pinned_selection_applied")
        Boolean pinnedSelectionApplied,

        @JsonProperty("reservation_generation")
        Integer reservationGeneration) {
}
