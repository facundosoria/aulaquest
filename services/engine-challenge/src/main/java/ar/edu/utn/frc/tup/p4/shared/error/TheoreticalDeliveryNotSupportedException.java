package ar.edu.utn.frc.tup.p4.shared.error;

import org.springframework.http.HttpStatus;

/** Theoretical attempts must be submitted in Tema 04, not through Motor. */
public class TheoreticalDeliveryNotSupportedException extends AttemptBusinessException {
    private static final long serialVersionUID = 1L;

    /** Signals that the student must submit through Tema 04. */
    public TheoreticalDeliveryNotSupportedException() {
        super("THEORETICAL_DELIVERY_NOT_SUPPORTED", HttpStatus.CONFLICT,
                "Submit theoretical attempts in Tema 04");
    }
}
