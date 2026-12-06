package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;

import java.math.BigDecimal;

/**
 * Orders of one course grouped by offer, status and cancellation reason,
 * read in a single query by {@link OrderRepository#summarizeSales}.
 */
public interface OrderSalesView {

    /**
     * Offer the grouped orders were placed on.
     *
     * @return offer identifier
     */
    Long getOfferId();

    /**
     * Terminal status shared by the grouped orders.
     *
     * @return order status
     */
    OrderStatus getStatus();

    /**
     * Cancellation reason shared by the grouped orders.
     *
     * @return the reason, or null when the orders are not cancelled
     */
    OrderCancellationReason getCancellationReason();

    /**
     * Number of orders in the group; each order buys one unit.
     *
     * @return number of orders
     */
    Long getOrders();

    /**
     * Sum of the price applied to the orders of the group.
     *
     * @return coins of the group
     */
    BigDecimal getCoins();
}
