package ar.edu.utn.frc.tup.p4.shared.error;

import org.springframework.http.HttpStatus;

/** Indicates that the authenticated student does not own the attempt. */
public class AttemptOwnershipException extends AttemptBusinessException {

    private static final long serialVersionUID = 1L;

    /** Creates the ownership failure without exposing the attempt owner. */
    public AttemptOwnershipException() {
        super("ATTEMPT_OWNERSHIP_FORBIDDEN", HttpStatus.FORBIDDEN,
                "The authenticated student does not own this attempt");
    }
}
