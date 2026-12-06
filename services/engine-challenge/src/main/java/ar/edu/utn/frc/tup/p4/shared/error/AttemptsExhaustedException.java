package ar.edu.utn.frc.tup.p4.shared.error;

import org.springframework.http.HttpStatus;

/**
 * An attempt that cannot pay with a life exceeded the normal retry allowance:
 * a NORMAL attempt past the allowance stakes a life (issue #449), an exam
 * never does and keeps the hard limit.
 */
public class AttemptsExhaustedException extends AttemptBusinessException {

    private static final long serialVersionUID = 1L;

    /** Creates the retry-limit conflict. */
    public AttemptsExhaustedException() {
        super("ATTEMPTS_EXHAUSTED", HttpStatus.CONFLICT,
                "The allowed attempts for this challenge were exhausted");
    }
}
