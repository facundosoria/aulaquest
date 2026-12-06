package ar.edu.utn.frc.tup.p4.shared.error;

import java.util.UUID;
import org.springframework.http.HttpStatus;

/** Indicates that the attempt requested for delivery does not exist. */
public class AttemptNotFoundException extends AttemptBusinessException {

    private static final long serialVersionUID = 1L;

    /** @param attemptId missing attempt identifier */
    public AttemptNotFoundException(UUID attemptId) {
        super("ATTEMPT_NOT_FOUND", HttpStatus.NOT_FOUND,
                "Attempt " + attemptId + " does not exist");
    }
}
