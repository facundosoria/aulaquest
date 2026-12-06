package com.utn.tpi.roadmap.support;

import com.utn.tpi.roadmap.common.organization.RoadmapOrganizations;

import java.util.Optional;
import java.util.UUID;

/** Test double that answers the same organization for every roadmap and course, without a database. */
public final class FixedRoadmapOrganizations extends RoadmapOrganizations {

    /** Organization answered for every lookup, empty when no roadmap exists. */
    private final Optional<UUID> organization;

    /** Answers {@link TestOrganization#ID} for every roadmap and course. */
    public FixedRoadmapOrganizations() {
        this(Optional.of(TestOrganization.ID));
    }

    /**
     * Answers the given organization for every roadmap and course.
     * @param fixedOrganization organization to answer, empty to simulate an unknown roadmap
     */
    public FixedRoadmapOrganizations(Optional<UUID> fixedOrganization) {
        super(null);
        this.organization = fixedOrganization;
    }

    @Override
    public Optional<UUID> ofRoadmap(UUID roadmapId) {
        return organization;
    }
}
