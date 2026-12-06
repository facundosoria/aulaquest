package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.shared.error.InvalidAttemptTimingException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Objects;
import lombok.NoArgsConstructor;
import org.springframework.stereotype.Component;

/** Calculates elapsed whole seconds between stored attempt timestamps. */
@Component
@NoArgsConstructor
public class AttemptResolutionDuration {
    /** Calculates a non-negative whole-second duration.
     * @param startedAt persisted start timestamp
     * @param submittedAt authoritative submission timestamp in the server zone
     * @return elapsed whole seconds
     */
    public long calculate(LocalDateTime startedAt, LocalDateTime submittedAt) {
        Objects.requireNonNull(startedAt, "startedAt must not be null");
        Objects.requireNonNull(submittedAt, "submittedAt must not be null");
        if (submittedAt.isBefore(startedAt)) {
            throw new InvalidAttemptTimingException();
        }
        return Duration.between(startedAt, submittedAt).getSeconds();
    }
}
