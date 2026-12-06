package com.utn.tpi.roadmap.common.organization;

import java.util.Optional;
import java.util.UUID;

/** Holds the organization resolved from request, event, or system context. */
public final class OrganizationContext {

    /** Organization bound to the current request, event, or background task. */
    private static final ThreadLocal<UUID> CURRENT_ORGANIZATION = new ThreadLocal<>();

    private OrganizationContext() {
    }

    /**
     * Returns the organization bound to the current execution.
     * @return current organization when one is available
     */
    public static Optional<UUID> current() {
        return Optional.ofNullable(CURRENT_ORGANIZATION.get());
    }

    /**
     * Returns the bound organization.
     * @return required tenant id
     * @throws IllegalStateException when no organization is bound
     */
    public static UUID requireCurrent() {
        UUID organizationId = CURRENT_ORGANIZATION.get();
        if (organizationId != null) {
            return organizationId;
        }
        throw new IllegalStateException("Organization context is required");
    }

    static UUID bind(UUID organizationId) {
        UUID previous = CURRENT_ORGANIZATION.get();
        CURRENT_ORGANIZATION.set(organizationId);
        return previous;
    }

    static void restore(UUID previous) {
        restoreValue(previous);
    }

    /**
     * Binds an organization for the current execution and restores the previous value.
     * @param organizationId organization to bind
     * @param action work executed with the organization context
     */
    @SuppressWarnings("PMD.UnusedLocalVariable")
    public static void withOrganization(UUID organizationId, Runnable action) {
        try (Scope scope = open(organizationId)) {
            action.run();
        }
    }

    /**
     * Binds an organization for the current execution and restores the previous value.
     * @param organizationId organization to bind
     * @param action work executed with the organization context
     * @param <T> result type
     * @return work result
     */
    @SuppressWarnings("PMD.UnusedLocalVariable")
    public static <T> T withOrganization(UUID organizationId, java.util.function.Supplier<T> action) {
        try (Scope scope = open(organizationId)) {
            return action.get();
        }
    }

    /**
     * Opens a context scope that restores the previous organization when closed.
     * @param organizationId trusted organization to bind
     * @return scope for try-with-resources
     */
    public static Scope open(UUID organizationId) {
        return new Scope(bind(java.util.Objects.requireNonNull(organizationId)));
    }

    /** Restorable organization context scope. */
    public static final class Scope implements AutoCloseable {
        /** Organization bound before this scope was opened. */
        private final UUID previous;

        /**
         * Creates a scope that restores the organization bound before it was opened.
         * @param previousOrganizationId organization to restore, if any
         */
        private Scope(UUID previousOrganizationId) {
            this.previous = previousOrganizationId;
        }

        @Override
        public void close() {
            restoreValue(previous);
        }
    }

    private static void restoreValue(UUID previous) {
        if (previous == null) {
            CURRENT_ORGANIZATION.remove();
        } else {
            CURRENT_ORGANIZATION.set(previous);
        }
    }
}
