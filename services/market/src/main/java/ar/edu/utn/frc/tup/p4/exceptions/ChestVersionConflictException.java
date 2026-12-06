package ar.edu.utn.frc.tup.p4.exceptions;

import org.springframework.http.HttpStatus;

/**
 * Thrown when the {@code version} sent to edit a chest is not its current
 * one, or a concurrent write won the race; nothing changes
 * (409 chest-version-conflict, US-12002).
 */
public class ChestVersionConflictException extends MarketException {

    /**
     * Serial version UID for serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Public explanation shared by every version conflict.
     */
    public static final String DEFAULT_MESSAGE =
            "El cofre fue modificado por otra operación. Volvé a consultarlo y reintentá con su versión actual.";

    /**
     * Constructs the exception for a stale version.
     *
     * @param currentVersion current version of the chest, may be null when unknown
     * @param cause underlying optimistic locking failure, may be null
     */
    public ChestVersionConflictException(Long currentVersion, Throwable cause) {
        super(HttpStatus.CONFLICT, MarketErrorCode.MARKET_CHEST_VERSION_CONFLICT,
                params("currentVersion", currentVersion), DEFAULT_MESSAGE, cause);
    }
}
