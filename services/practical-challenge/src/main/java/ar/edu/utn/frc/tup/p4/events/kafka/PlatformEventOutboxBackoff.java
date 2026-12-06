package ar.edu.utn.frc.tup.p4.events.kafka;

import java.time.Duration;

/** Wait between the delivery attempts of an outbox event: it doubles after each failure up to a ceiling. */
@SuppressWarnings("PMD.CommentSize")
final class PlatformEventOutboxBackoff {

    private PlatformEventOutboxBackoff() {
    }

    /**
     * Computes the wait after a failed attempt.
     * @param failedAttempts failed attempts so far, including the one that just failed (1 or more)
     * @param initial wait after the first failure
     * @param max ceiling of the wait
     * @return {@code initial} doubled once per earlier failure, never above {@code max}
     */
    static Duration delay(int failedAttempts, Duration initial, Duration max) {
        Duration delay = initial;
        for (int failure = 1; failure < failedAttempts; failure++) {
            if (delay.compareTo(max) >= 0) {
                break;
            }
            delay = delay.multipliedBy(2);
        }
        return delay.compareTo(max) > 0 ? max : delay;
    }
}
