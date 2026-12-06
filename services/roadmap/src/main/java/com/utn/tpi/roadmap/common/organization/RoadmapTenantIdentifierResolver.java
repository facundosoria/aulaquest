package com.utn.tpi.roadmap.common.organization;

import org.hibernate.context.spi.CurrentTenantIdentifierResolver;

import java.util.UUID;

/** Resolves the organization used by the current Hibernate session. */
public final class RoadmapTenantIdentifierResolver implements CurrentTenantIdentifierResolver<UUID> {

    /**
     * Placeholder tenant used only while Spring validates repositories at startup,
     * before any request, event or job can persist a row.
     */
    private static final UUID BOOTSTRAP_TENANT = new UUID(0L, 0L);

    /** Whether repository startup validation has completed. */
    private volatile boolean bootstrapComplete;

    /** Creates a resolver in the repository bootstrap phase. */
    public RoadmapTenantIdentifierResolver() {
        this.bootstrapComplete = false;
    }

    /**
     * Requires a bound organization after repository bootstrap.
     * @return organization id for the current persistence session
     */
    @Override
    public UUID resolveCurrentTenantIdentifier() {
        return OrganizationContext.current().orElseGet(() -> {
            if (!bootstrapComplete) {
                return BOOTSTRAP_TENANT;
            }
            throw new IllegalStateException("Organization context is required");
        });
    }

    /**
     * Marks repository initialization complete.
     */
    public void completeBootstrap() {
        bootstrapComplete = true;
    }

    @Override
    public boolean validateExistingCurrentSessions() {
        return false;
    }
}
