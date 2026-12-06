package ar.edu.utn.frc.tup.p4.models;

/**
 * Issue #180: the endpoints that accept an {@code Idempotency-Key}. The same key on two of them is two keys.
 */
public enum IdempotentOperation {
    /** {@code POST /items}. */
    ITEM_CREATE,
    /** {@code POST /contents}. */
    CONTENT_COMPOSE
}
