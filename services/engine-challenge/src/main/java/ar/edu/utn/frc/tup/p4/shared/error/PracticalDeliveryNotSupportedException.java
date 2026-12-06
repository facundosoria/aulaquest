package ar.edu.utn.frc.tup.p4.shared.error;

import org.springframework.http.HttpStatus;

/** Practical attempts must be submitted in Tema 05, not through Motor. */
public class PracticalDeliveryNotSupportedException extends AttemptBusinessException {

    private static final long serialVersionUID = 1L;

    /** Rejects a practical submission through Motor's theoretical delivery API. */
    public PracticalDeliveryNotSupportedException() {
        super("PRACTICAL_DELIVERY_NOT_SUPPORTED", HttpStatus.CONFLICT,
                "Submit practical attempts in Tema 05");
    }
}
