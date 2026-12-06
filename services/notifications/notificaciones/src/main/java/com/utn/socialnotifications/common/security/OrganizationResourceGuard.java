package com.utn.socialnotifications.common.security;

import ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.authz.ResourceOrgGuard;
import com.utn.socialnotifications.chat.course.service.CourseProjectionService;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/** Applies the starter's hidden-resource rule to organization-owned resources. */
@Component
public class OrganizationResourceGuard {

    /** Resolves the trusted request organization. */
    private final OrganizationContext organizationContext;

    /** Compares a persisted resource owner with the trusted caller organization. */
    private final ResourceOrgGuard resourceOrgGuard;

    /** Course ownership projection. */
    private final CourseProjectionService courses;

    /** Channel ownership projection. */
    private final ChatChannelRepository channels;

    /**
     * Creates the course resource guard.
     *
     * @param organizations trusted organization context.
     * @param guard starter resource guard.
     * @param courseProjections projected courses.
     */
    @Autowired
    public OrganizationResourceGuard(final OrganizationContext organizations,
                                     final ResourceOrgGuard guard,
                                     final CourseProjectionService courseProjections,
                                     final ChatChannelRepository channelRepository) {
        this.organizationContext = organizations;
        this.resourceOrgGuard = guard;
        this.courses = courseProjections;
        this.channels = channelRepository;
    }

    /** Creates a guard for unit tests that only exercise course ownership. */
    public OrganizationResourceGuard(final OrganizationContext organizations,
                                     final ResourceOrgGuard guard,
                                     final CourseProjectionService courseProjections) {
        this(organizations, guard, courseProjections, null);
    }

    /** Creates a guard that fails closed when used without its required collaborators. */
    public OrganizationResourceGuard() {
        this(new OrganizationContext(), null, null, null);
    }

    /**
     * Hides a missing or cross-organization course.
     *
     * @param courseId course identifier from the route or persisted child row.
     */
    public void requireCourse(final UUID courseId) {
        if (courses == null) {
            throw new ResourceNotFoundException();
        }
        UUID owner = courses.ownerOf(courseId).orElseThrow(ResourceNotFoundException::new);
        requireOwner(owner);
    }

    /**
     * Hides a persisted resource whose owning organization differs from the caller's.
     *
     * @param organizationId organization stored on the resource.
     */
    public void requireOrganization(final UUID organizationId) {
        requireOwner(organizationId);
    }

    /**
     * Hides a missing or cross-organization channel.
     *
     * @param channelId channel identifier.
     */
    public void requireChannel(final UUID channelId) {
        if (channels == null) {
            throw new ResourceNotFoundException();
        }
        UUID owner = channels.findById(channelId).map(ChatChannel::getOrganizationId)
                .orElseThrow(ResourceNotFoundException::new);
        requireOwner(owner);
    }

    /**
     * Resolves the current request organization or hides a missing context.
     *
     * @return caller organization identifier.
     */
    public UUID currentOrganizationId() {
        return organizationContext.currentOrganizationId();
    }

    private void requireOwner(final UUID organizationId) {
        if (resourceOrgGuard == null) {
            throw new ResourceNotFoundException();
        }
        organizationContext.require(resourceOrgGuard, organizationId);
    }
}
