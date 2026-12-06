package ar.edu.utn.frc.tup.p4.shared.integration.market.client;

import ar.edu.utn.frc.tup.p4.shared.integration.market.dto.ReservedItem;
import java.util.Collections;
import java.util.List;

/**
 * Outcome of a successful Accounting reservation.
 *
 * @param lifeHoldId Accounting hold identifier; null when no life was reserved
 * @param reservedItems items reserved for the attempt with their effects
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.UnusedAssignment"})
public record ReservationOutcome(String lifeHoldId, List<ReservedItem> reservedItems) {

    /**
     * Compact constructor creating an immutable copy of the reserved items.
     *
     * @param lifeHoldId Accounting hold identifier; null when no life was reserved
     * @param reservedItems items reserved for the attempt with their effects
     */
    public ReservationOutcome {
        reservedItems = reservedItems != null ? List.copyOf(reservedItems) : Collections.emptyList();
    }
}
