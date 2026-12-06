package com.utn.socialnotifications.chat.architecture.fixtures.feature.controller;

import com.utn.socialnotifications.chat.course.model.CourseMembershipProjection;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;

/**
 * Fixture for R2, for the case an enumerated package list used to miss: a controller that lives in
 * a feature's own {@code controller} package and writes through that feature's own
 * {@code repository} package.
 *
 * <p>Both halves matter. Before the rule matched transport by package shape, nothing under
 * {@code ..chat.<feature>.controller..} was transport, and before it matched repositories the same
 * way, nothing under {@code ..chat.<feature>.repository..} was a repository. A fixture that held
 * {@code ..chat.repository..} from {@code ..chat.controller..} would have passed under the old
 * wording too and would prove nothing about the gap.</p>
 *
 * <p>Its package sits under the architecture fixtures so importing it never drags a real feature's
 * classes in, and the repository it abuses belongs to a feature that has no controller of its own,
 * so the fixture cannot be read as a comment on real code. Never referenced by production code.</p>
 */
public class FeatureControllerWritingThroughRepository {

    private final CourseMembershipProjectionRepository membershipRepository;

    /**
     * Creates the fixture.
     *
     * @param repository repository the fixture must hold to break the dependency rule
     */
    public FeatureControllerWritingThroughRepository(final CourseMembershipProjectionRepository repository) {
        this.membershipRepository = repository;
    }

    /**
     * Writes through the repository, which the write rule must reject with no exception available.
     *
     * @param membership row the fixture saves straight from the transport layer
     */
    public void save(final CourseMembershipProjection membership) {
        membershipRepository.save(membership);
    }
}
