package ar.edu.utn.frc.tup.p4.shared.error;

import java.util.UUID;
import org.springframework.http.HttpStatus;

/** Indicates the attempt has no settled closure to reverse. */
public class AttemptNotSettledException extends AttemptBusinessException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates the not-settled conflict.
     *
     * @param attemptId attempt that was asked to be reversed
     * @param reason why the attempt cannot be reversed
     */
    public AttemptNotSettledException(UUID attemptId, String reason) {
        super("ATTEMPT_NOT_SETTLED", HttpStatus.CONFLICT,
                "Attempt " + attemptId + " cannot be reversed: " + reason);
    }
}
