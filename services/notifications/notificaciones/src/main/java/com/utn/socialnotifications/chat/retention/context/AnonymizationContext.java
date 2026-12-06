package com.utn.socialnotifications.chat.retention.context;

import java.util.function.Supplier;

/**
 * Context holder for the internal anonymization process (HU 5/2 - T04, BR-02).
 * Allows the anonymization process to bypass message retention restrictions.
 */
@SuppressWarnings("PMD.CommentSize")
public final class AnonymizationContext {

    /** Thread-local state indicating whether anonymization is currently active. */
    private static final ThreadLocal<Boolean> ANONYMIZATION_ACTIVE = ThreadLocal.withInitial(() -> Boolean.FALSE);

    private AnonymizationContext() {
        // Utility class.
    }

    /**
     * Checks if anonymization process is currently active in this thread.
     *
     * @return true if active.
     */
    public static boolean isAnonymizationInProgress() {
        return Boolean.TRUE.equals(ANONYMIZATION_ACTIVE.get());
    }

    /**
     * Runs an action within an anonymization context bypass.
     *
     * @param action runnable action to execute.
     */
    public static void runWithAnonymization(final Runnable action) {
        ANONYMIZATION_ACTIVE.set(Boolean.TRUE);
        try {
            action.run();
        } finally {
            ANONYMIZATION_ACTIVE.remove();
        }
    }

    /**
     * Executes a supplier within an anonymization context bypass.
     *
     * @param <T> result type.
     * @param supplier supplier to execute.
     * @return supplier execution result.
     */
    public static <T> T supplyWithAnonymization(final Supplier<T> supplier) {
        ANONYMIZATION_ACTIVE.set(Boolean.TRUE);
        try {
            return supplier.get();
        } finally {
            ANONYMIZATION_ACTIVE.remove();
        }
    }
}
