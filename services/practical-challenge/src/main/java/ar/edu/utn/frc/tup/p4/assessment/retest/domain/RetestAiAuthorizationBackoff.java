package ar.edu.utn.frc.tup.p4.assessment.retest.domain;

import java.time.Duration;
import java.time.Instant;

/**
 * How the worker spaces and caps its tries to authorize, on behalf of the professor who asked for a batch, the AI
 * reinference of an item that cannot be authorized: it waits 30 seconds after the first failure, doubles the wait
 * after each one up to one hour, and gives up after {@link #MAX_ATTEMPTS} failures. The manual route of the professor
 * is not bound by it.
 */
@SuppressWarnings("PMD.CommentSize")
public final class RetestAiAuthorizationBackoff {

    /** Failures after which the worker stops trying by itself. */
    public static final int MAX_ATTEMPTS = 6;

    /** Wait after the first failure. */
    public static final Duration BASE_DELAY = Duration.ofSeconds(30);

    /** Longest wait between two tries. */
    public static final Duration MAX_DELAY = Duration.ofHours(1);

    private RetestAiAuthorizationBackoff() {
    }

    /**
     * Tells when the worker may try again after a failure.
     * @param failedAt when the try failed
     * @param attempts how many tries have failed, this one included, at least 1
     * @return the instant of the next try
     */
    public static Instant nextTryAfter(Instant failedAt, int attempts) {
        int doublings = Math.max(0, Math.min(attempts - 1, MAX_ATTEMPTS));
        Duration delay = BASE_DELAY.multipliedBy(1L << doublings);
        return failedAt.plus(delay.compareTo(MAX_DELAY) > 0 ? MAX_DELAY : delay);
    }

    /**
     * Tells whether the worker gave up on the item.
     * @param attempts how many tries have failed
     * @return true at the ceiling
     */
    public static boolean exhausted(int attempts) {
        return attempts >= MAX_ATTEMPTS;
    }
}
