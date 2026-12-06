package ar.edu.utn.frc.tup.p4.shared.error;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import java.util.UUID;
import org.springframework.http.HttpStatus;

/** Indicates that the attempt was already closed, so it cannot be annulled again. */
public class AttemptAlreadyClosedException extends AttemptBusinessException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates the already-closed conflict.
     *
     * @param attemptId attempt that was asked to be annulled
     * @param status status the attempt already had
     */
    public AttemptAlreadyClosedException(UUID attemptId, AttemptStatus status) {
        super("ATTEMPT_ALREADY_CLOSED", HttpStatus.CONFLICT,
                "Attempt " + attemptId + " is already closed: " + status);
    }
}
