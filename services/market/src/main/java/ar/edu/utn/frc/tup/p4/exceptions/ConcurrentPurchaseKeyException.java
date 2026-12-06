package ar.edu.utn.frc.tup.p4.exceptions;

/**
 * Internal signal (US-12004 T04): a chest purchase found, under the chest
 * row lock, an order already saved with its idempotency key by a concurrent
 * request. The idempotency service handles it like the violation of the key
 * constraint and replays the winner; it never reaches the client.
 */
public class ConcurrentPurchaseKeyException extends RuntimeException {

    /**
     * Serial version UID for serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Constructs the signal for the key the concurrent request already used.
     *
     * @param idempotencyKey the key found under the lock
     */
    public ConcurrentPurchaseKeyException(String idempotencyKey) {
        super("Idempotency key already used by a concurrent purchase: " + idempotencyKey);
    }
}
