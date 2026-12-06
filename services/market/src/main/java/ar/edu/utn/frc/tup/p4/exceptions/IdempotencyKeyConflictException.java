package ar.edu.utn.frc.tup.p4.exceptions;

import org.springframework.http.HttpStatus;

/**
 * Thrown when an idempotency key was already used for a different purchase
 * or goal contribution (different content or a different student). The
 * message names the operation but never reveals who owns the conflicting
 * request or what it was for.
 */
public class IdempotencyKeyConflictException extends MarketException {

    /**
     * Serial version UID for serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Constructs the exception for a key reused by a different purchase.
     *
     * @param idempotencyKey the key that was reused
     */
    public IdempotencyKeyConflictException(String idempotencyKey) {
        this(idempotencyKey, "una compra distinta");
    }

    /**
     * Constructs the exception naming the operation that already used the key
     * (US-9473), e.g. {@code "un aporte distinto"}.
     *
     * @param idempotencyKey the key that was reused
     * @param conflictingOperation operation that already used the key, in Spanish
     */
    public IdempotencyKeyConflictException(String idempotencyKey, String conflictingOperation) {
        super(HttpStatus.CONFLICT, MarketErrorCode.MARKET_IDEMPOTENCY_KEY_CONFLICT, null,
                String.format("La clave de idempotencia '%s' ya fue utilizada para %s.", idempotencyKey, conflictingOperation));
    }
}
