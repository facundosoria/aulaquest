package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

/**
 * A sliding-window rate limit over string keys: a key may make a bounded number of requests
 * inside the window, every accepted request counts, and a refused one does not, so waiting the
 * advised time is enough. {@link SlidingWindowRateLimiter} keeps the count in the memory of one
 * instance; {@link JdbcSlidingWindowRateLimiter} keeps it in PostgreSQL, shared by every replica
 * (S3-HU16).
 */
@SuppressWarnings("PMD.CommentSize")
public interface SlidingWindowCounter {

    /**
     * Counts a request of a key and refuses it when the key is over the limit.
     * @param key the key to count, normally a source address or a session id
     * @throws ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SourceRateLimitedException
     *         when the key made too many requests
     */
    void acquire(String key);

    /**
     * Gives back one request of a key that turned out not to count: its most recent one inside the
     * window. A limit that counts only failures (the exchange) acquires first, so parallel requests
     * cannot slip past it, and releases the request once it succeeded. Nothing happens when the key
     * has no request inside the window.
     * @param key the key whose request is given back
     */
    void release(String key);

    /** Forgets the requests that left the window. */
    void evictIdle();

    /**
     * Gives how many keys are tracked.
     * @return the number of keys with a request inside the window, or not yet evicted
     */
    int trackedKeys();
}
