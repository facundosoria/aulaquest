package ar.edu.utn.frc.tup.p4.shared.error;

import java.util.UUID;
import org.springframework.http.HttpStatus;

/** Indicates the attempt already has a reversal and cannot repeat it. */
public class AttemptAlreadyReversedException extends AttemptBusinessException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates the already-reversed conflict.
     *
     * @param attemptId attempt that was asked to be reversed
     */
    public AttemptAlreadyReversedException(UUID attemptId) {
        super("ATTEMPT_ALREADY_REVERSED", HttpStatus.CONFLICT,
                "Attempt " + attemptId + " was already reversed");
    }

    /**
     * Creates the already-reversed conflict keeping the failure that caused it.
     *
     * @param attemptId attempt that was asked to be reversed
     * @param cause concurrent violation that lost the race
     */
    public AttemptAlreadyReversedException(UUID attemptId, Throwable cause) {
        super("ATTEMPT_ALREADY_REVERSED", HttpStatus.CONFLICT,
                "Attempt " + attemptId + " was already reversed", cause);
    }
}
