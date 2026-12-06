package com.utn.tpi.roadmap.common.organization;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Reads the organization persisted on a roadmap without opening a tenant-scoped
 * Hibernate session, for callers that run without a request organization.
 */
@Component
public class RoadmapOrganizations {

    /** Cross-organization lookup. */
    private final JdbcTemplate jdbc;

    /**
     * Creates the lookup.
     * @param template database connection
     */
    public RoadmapOrganizations(JdbcTemplate template) {
        this.jdbc = template;
    }

    /**
     * Finds the organization of a roadmap, including a removed one.
     * @param roadmapId roadmap id
     * @return persisted organization, if the row exists
     */
    public Optional<UUID> ofRoadmap(UUID roadmapId) {
        return first("SELECT organization_id FROM roadmap WHERE id = ?", roadmapId);
    }

    /**
     * Runs work bound to the organization persisted on a roadmap.
     * @param roadmapId roadmap that owns the work
     * @param action work executed in that organization
     * @param <T> result type
     * @return work result
     * @throws IllegalStateException when the roadmap has no persisted organization
     */
    public <T> T withRoadmapOrganization(UUID roadmapId, Supplier<T> action) {
        UUID organizationId = ofRoadmap(roadmapId).orElseThrow(
                () -> new IllegalStateException("No organization found for roadmap " + roadmapId));
        return OrganizationContext.withOrganization(organizationId, action);
    }

    private Optional<UUID> first(String sql, UUID id) {
        return jdbc.query(sql, (resultSet, rowNumber) -> resultSet.getObject(1, UUID.class), id)
                .stream().findFirst();
    }
}
