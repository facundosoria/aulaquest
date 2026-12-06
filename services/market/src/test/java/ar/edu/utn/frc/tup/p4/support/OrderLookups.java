package ar.edu.utn.frc.tup.p4.support;

import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;

import java.util.Optional;

/**
 * Test-only lookups that production code must not have: an order read by a
 * client-supplied key across every organization.
 */
public final class OrderLookups {

    private OrderLookups() {
    }

    /**
     * Finds the order that holds an idempotency key, whatever its organization.
     *
     * @param orders repository to read
     * @param idempotencyKey key to look for
     * @return the order with that key, if any
     */
    public static Optional<OrderEntity> byIdempotencyKey(OrderRepository orders, String idempotencyKey) {
        return orders.findAll().stream().filter(order -> idempotencyKey.equals(order.getIdempotencyKey()))
                .findFirst();
    }
}
