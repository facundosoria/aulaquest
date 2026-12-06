package ar.edu.utn.frc.tup.p4.shared.error;

import org.springframework.http.HttpStatus;

/** Indicates that a concurrent request attempted to create an active attempt. */
public class ActiveAttemptExistsException extends AttemptBusinessException {

    private static final long serialVersionUID = 1L;

    /** Creates the active-attempt conflict. */
    public ActiveAttemptExistsException() {
        super("ACTIVE_ATTEMPT_EXISTS", HttpStatus.CONFLICT,
                "An active attempt already exists");
    }

    /** Creates the active-attempt conflict detected by the database.
     * @param cause unique constraint violation that detected the race
     */
    public ActiveAttemptExistsException(Throwable cause) {
        super("ACTIVE_ATTEMPT_EXISTS", HttpStatus.CONFLICT,
                "An active attempt already exists", cause);
    }
}
