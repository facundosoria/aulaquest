package ar.edu.utn.frc.tup.p4.shared.error;

import java.time.Instant;
import org.springframework.http.HttpStatus;

/** The minimum wait between attempts has not elapsed yet. */
public class AttemptCooldownActiveException extends AttemptBusinessException {

    private static final long serialVersionUID = 1L;
    /** Instant from which a new attempt can be opened. */
    private final Instant availableAt;

    /** Creates the conflict for an attempt opened before the cooldown ends.
     * @param openingInstant instant from which a new attempt can be opened
     */
    public AttemptCooldownActiveException(Instant openingInstant) {
        super("ATTEMPT_COOLDOWN_ACTIVE", HttpStatus.CONFLICT,
                "The minimum wait between attempts has not elapsed");
        availableAt = openingInstant;
    }

    /** @return instant from which a new attempt can be opened */
    public Instant getAvailableAt() {
        return availableAt;
    }
}
