package com.utn.socialnotifications.chat.message.ratelimit;

import java.util.concurrent.Callable;
import java.util.function.Supplier;

/**
 * Thread-local context to bypass the per-user send rate limit during authorized batch broadcasts (L5).
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidThrowingRawExceptionTypes", "PMD.SignatureDeclareThrowsException"})
public final class BroadcastRateLimiterBypass {

    /** Thread-local flag signaling that the rate limiter must be bypassed. */
    private static final ThreadLocal<Boolean> ACTIVE = ThreadLocal.withInitial(() -> Boolean.FALSE);

    private BroadcastRateLimiterBypass() {
    }

    /**
     * Checks whether the current thread is operating under a rate limiter bypass.
     *
     * @return true if bypassed.
     */
    public static boolean isBypassed() {
        return Boolean.TRUE.equals(ACTIVE.get());
    }

    /**
     * Executes the given action under rate limit bypass.
     *
     * @param <T> return type.
     * @param action supplier action.
     * @return action result.
     */
    public static <T> T run(final Supplier<T> action) {
        ACTIVE.set(Boolean.TRUE);
        try {
            return action.get();
        } finally {
            ACTIVE.remove();
        }
    }

    /**
     * Executes the given callable action under rate limit bypass.
     *
     * @param <T> return type.
     * @param action callable action.
     * @return action result.
     * @throws Exception if callable fails.
     */
    public static <T> T execute(final Callable<T> action) throws Exception {
        ACTIVE.set(Boolean.TRUE);
        try {
            return action.call();
        } finally {
            ACTIVE.remove();
        }
    }
}
