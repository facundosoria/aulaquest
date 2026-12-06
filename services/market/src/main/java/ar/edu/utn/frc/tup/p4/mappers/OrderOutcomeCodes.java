package ar.edu.utn.frc.tup.p4.mappers;

import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.MarketException;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderRejectionReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;

import java.util.Map;

/**
 * Resolves the stable outcome {@code code} and its {@code params} of an
 * order that ended without delivering the item (US-9515), shared by the SSE
 * frame and the order list/detail so both report the same code. The
 * {@code reason} values and Spanish texts stay as they are; the code is added
 * next to them.
 */
public final class OrderOutcomeCodes {

    /**
     * Utility class, not instantiable.
     */
    private OrderOutcomeCodes() {
    }

    /**
     * Resolves the outcome code of an order.
     *
     * @param order the order
     * @param defaultRejection reason assumed for a {@code REJECTED} order
     *     without a recorded one, the same the caller renders as text
     * @return the code, or null when the order did not end in a failure
     */
    public static MarketErrorCode resolve(OrderEntity order, OrderRejectionReason defaultRejection) {
        if (order.isSettledUncredited()) {
            return MarketErrorCode.MARKET_SETTLED_UNCREDITED;
        }
        OrderStatus status = order.getStatus();
        if (status == OrderStatus.REJECTED_INSUFFICIENT_FUNDS || status == OrderStatus.REJECTED) {
            OrderRejectionReason fallback = status == OrderStatus.REJECTED
                    ? defaultRejection : OrderRejectionReason.INSUFFICIENT_FUNDS;
            return forRejection(order.getRejectionReason() != null ? order.getRejectionReason() : fallback);
        }
        if (status == OrderStatus.EXPIRED) {
            return MarketErrorCode.MARKET_HOLD_EXPIRED;
        }
        if (status == OrderStatus.CANCELLED) {
            return forCancellation(order.getCancellationReason());
        }
        return null;
    }

    /**
     * Builds the params of an outcome code.
     *
     * @param order the order
     * @param code its outcome code, may be null
     * @return {@code holdReason} for a rejected hold, otherwise empty;
     *     historical orders do not store the effective course maximum
     */
    public static Map<String, Object> params(OrderEntity order, MarketErrorCode code) {
        if (code == MarketErrorCode.MARKET_HOLD_REJECTED && order.getRejectionReason() != null) {
            return MarketException.params("holdReason", order.getRejectionReason().name());
        }
        return Map.of();
    }

    /**
     * Maps a typed rejection reason to its code; the seven technical hold
     * reasons share {@code MARKET_HOLD_REJECTED}.
     *
     * @param reason the rejection reason
     * @return its code
     */
    public static MarketErrorCode forRejection(OrderRejectionReason reason) {
        return switch (reason) {
            case LIFE_CAP_REACHED -> MarketErrorCode.MARKET_LIFE_CAP_REACHED;
            case INSUFFICIENT_FUNDS -> MarketErrorCode.MARKET_INSUFFICIENT_FUNDS;
            case ACCOUNT_NOT_FOUND -> MarketErrorCode.MARKET_COIN_ACCOUNT_NOT_FOUND;
            case ACCOUNT_INACTIVE -> MarketErrorCode.MARKET_COIN_ACCOUNT_INACTIVE;
            case HOLD_ALREADY_EXISTS, HOLD_NOT_FOUND, INVALID_HOLD_STATE, INVALID_AMOUNT, INVALID_ORDER_TYPE,
                 INVALID_TTL, MALFORMED_COMMAND -> MarketErrorCode.MARKET_HOLD_REJECTED;
            case PROVISION_FAILED, AI_CREDITS_UNAVAILABLE -> MarketErrorCode.MARKET_PURCHASE_FAILED;
        };
    }

    /**
     * Maps a cancellation cause to its code; {@code null} (a legacy row)
     * is the item provision failure, like its text.
     *
     * @param cause the recorded cancellation cause, possibly null
     * @return its code
     */
    public static MarketErrorCode forCancellation(OrderCancellationReason cause) {
        if (cause == null) {
            return MarketErrorCode.MARKET_ITEM_PROVISION_FAILED;
        }
        return switch (cause) {
            case HOLD_NOT_SETTLED -> MarketErrorCode.MARKET_HOLD_NOT_SETTLED;
            case CONFIRMATION_DEADLINE_EXCEEDED -> MarketErrorCode.MARKET_CONFIRMATION_DEADLINE_EXCEEDED;
            case ITEM_PROVISION_FAILED, ITEM_CREDIT_FAILED -> MarketErrorCode.MARKET_ITEM_PROVISION_FAILED;
            case CANCELLED_BY_STUDENT -> null;
            case MEMBERSHIP_NO_LONGER_VALID -> MarketErrorCode.MARKET_MEMBERSHIP_NO_LONGER_VALID;
        };
    }
}
