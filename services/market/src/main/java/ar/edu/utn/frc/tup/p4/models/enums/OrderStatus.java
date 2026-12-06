package ar.edu.utn.frc.tup.p4.models.enums;

import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * State machine for the {@code Orden} purchase saga: the valid states and the
 * canonical transition table. Every ordered pair not present here is invalid,
 * including self-transitions. Cancellation by the student (US-9733) allows
 * transitioning to {@link #CANCELLED} directly from {@link #CREATED},
 * {@link #HOLD_REQUESTED}, and {@link #HOLD_GRANTED}.
 */
public enum OrderStatus {

    /**
     * Order created; stock reserved when the offer has finite stock.
     */
    CREATED,
    /**
     * Hold requested to Banco.
     */
    HOLD_REQUESTED,
    /**
     * Hold created by Banco (its {@code HOLD_CREATED} event). Named
     * {@code HOLD_GRANTED}, not {@code HOLD_CONFIRMED}, to avoid colliding
     * with Banco's later {@code HOLD_CONFIRMED} event, which fires at
     * final-debit commit and drives {@link #CONFIRMED} instead.
     */
    HOLD_GRANTED,
    /**
     * Item provisioning requested to Inventario, with the coin hold already
     * granted. In flight, mirroring {@link #HOLD_REQUESTED}.
     */
    ITEM_PROVISION_REQUESTED,
    /**
     * Item provisioned by Inventario. Non-terminal hand-off: only the charge
     * confirmation (T05) may leave it, either to {@link #CONFIRMED} on a
     * settled debit or to {@link #CANCELLED} when Banco reports the hold
     * already released or expired (D6).
     */
    ITEM_PROVISIONED,
    /**
     * Purchase settled. Terminal.
     */
    CONFIRMED,
    /**
     * Banco rejected the hold for insufficient balance. Terminal.
     */
    REJECTED_INSUFFICIENT_FUNDS,
    /**
     * Accounting rejected the hold for reasons other than insufficient balance
     * (cause in {@code OrderEntity.rejectionReason}, DEC-009, US-5193 T07).
     * Terminal.
     */
    REJECTED,
    /**
     * Purchase ended without a completed charge; cause in
     * {@code OrderEntity.cancellationReason}. Terminal.
     */
    CANCELLED,
    /**
     * Hold TTL elapsed before settlement. Terminal.
     */
    EXPIRED,
    /**
     * Wire-response label only (mapped by {@code PurchaseOrderMapper} from a
     * persisted {@code CREATED} order). Never persisted as an order's actual
     * status in this flow: zero incoming and zero outgoing edges in the
     * canonical transition table (D1).
     */
    PROCESSING;

    /**
     * Canonical transition table: each state mapped to the states it may move to.
     */
    private static final Map<OrderStatus, Set<OrderStatus>> VALID_TRANSITIONS;

    static {
        Map<OrderStatus, Set<OrderStatus>> transitions = new EnumMap<>(OrderStatus.class);
        transitions.put(CREATED, EnumSet.of(HOLD_REQUESTED, CANCELLED, REJECTED));
        transitions.put(HOLD_REQUESTED, EnumSet.of(
                HOLD_GRANTED, REJECTED_INSUFFICIENT_FUNDS, REJECTED, EXPIRED, CANCELLED));
        transitions.put(HOLD_GRANTED, EnumSet.of(ITEM_PROVISION_REQUESTED, EXPIRED, CANCELLED));
        transitions.put(ITEM_PROVISION_REQUESTED, EnumSet.of(ITEM_PROVISIONED, CANCELLED));
        transitions.put(ITEM_PROVISIONED, EnumSet.of(CONFIRMED, CANCELLED));
        transitions.put(CONFIRMED, EnumSet.noneOf(OrderStatus.class));
        transitions.put(REJECTED_INSUFFICIENT_FUNDS, EnumSet.noneOf(OrderStatus.class));
        transitions.put(REJECTED, EnumSet.noneOf(OrderStatus.class));
        transitions.put(CANCELLED, EnumSet.noneOf(OrderStatus.class));
        transitions.put(EXPIRED, EnumSet.noneOf(OrderStatus.class));
        VALID_TRANSITIONS = Collections.unmodifiableMap(transitions);
    }

    /**
     * Indicates whether moving from this state to the given target is allowed.
     *
     * @param target candidate destination state; a null target is never allowed
     * @return true when the ordered pair belongs to the canonical transition table
     */
    public boolean canTransitionTo(OrderStatus target) {
        return VALID_TRANSITIONS.getOrDefault(this, Collections.emptySet()).contains(target);
    }
}
