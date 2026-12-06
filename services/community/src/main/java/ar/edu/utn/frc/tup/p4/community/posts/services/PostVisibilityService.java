package ar.edu.utn.frc.tup.p4.community.posts.services;

import ar.edu.utn.frc.tup.p4.community.challenges.services.ChallengeReleaseService;
import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.OrganizationPolicy;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Domain service evaluating visibility rules for posts (D9 and D18).
 */
@Service
public class PostVisibilityService {

    /** Post type indicating a challenge resolution. */
    private static final String CHALLENGE_RESOLUTION = "CHALLENGE_RESOLUTION";

    /** Status of posts hidden by moderation. */
    public static final String STATUS_HIDDEN = "HIDDEN";

    /** Cohort role that may see content hidden by moderation. */
    private static final String STUDENT_MODERATOR_ROLE = CommunityRole.STUDENT_MODERATOR.name();

    /** Decides whether the resolutions of a challenge are released in a cohort. */
    private final ChallengeReleaseService releaseService;

    /** Repository for cohort communities. */
    private final CohortCommunityJpaRepository cohortRepository;

    /** Enforces the organization that owns a resolution's cohort. */
    private final OrganizationPolicy organizationPolicy;

    /**
     * Constructs the visibility service.
     *
     * @param pReleaseService release of challenge resolutions (D18)
     * @param pCohortRepository repository for cohort communities
     * @param pOrganizationPolicy policy for the owning organization
     */
    @Autowired
    public PostVisibilityService(ChallengeReleaseService pReleaseService,
            CohortCommunityJpaRepository pCohortRepository, OrganizationPolicy pOrganizationPolicy) {
        this.releaseService = pReleaseService;
        this.cohortRepository = pCohortRepository;
        this.organizationPolicy = pOrganizationPolicy;
    }

    /**
     * Compatibility constructor for single-organization callers.
     * @param pReleaseService release of challenge resolutions
     * @param pCohortRepository repository for cohort communities
     */
    public PostVisibilityService(ChallengeReleaseService pReleaseService,
            CohortCommunityJpaRepository pCohortRepository) {
        this(pReleaseService, pCohortRepository, new OrganizationPolicy());
    }

    /**
     * Determines whether a user can view a given post in general listings.
     *
     * @param post post entity
     * @param user current user identity
     * @return true if visible, false otherwise
     */
    public boolean canViewPost(PostEntity post, UserIdentity user) {
        return post != null && !post.isDeleted() && canViewActivePost(post, user);
    }

    /**
     * Determines whether a user can view a post thread. A deleted thread only
     * opens for whoever sees hidden content, to audit it.
     *
     * @param post post entity
     * @param user current user identity
     * @return true if post thread is visible, false otherwise
     */
    public boolean canViewPostThread(PostEntity post, UserIdentity user) {
        return post != null && !deletedFrom(post, user) && canViewActivePost(post, user);
    }

    /**
     * Tells whether the post was deleted and the user may not audit it.
     *
     * @param post post entity
     * @param user current user identity
     * @return true if the deleted state keeps the user from opening the post
     */
    public boolean deletedFrom(PostEntity post, UserIdentity user) {
        return post.isDeleted() && !seesHiddenContent(user);
    }

    /**
     * Determines whether the user may see content hidden by moderation
     * (HU-C6.2 rule): current student moderators and teachers.
     *
     * @param user user identity, possibly enriched with the effective role
     * @return true for staff, administration and student moderators
     */
    public boolean seesHiddenContent(UserIdentity user) {
        return user != null && (user.isStaffOrAdmin() || user.hasRole(STUDENT_MODERATOR_ROLE));
    }

    /**
     * Determines whether the user may read the text of content that moderation
     * hid: whoever sees hidden content and the author of that content.
     *
     * @param user user identity, possibly enriched with the effective role
     * @param authorUserId author of the hidden content
     * @return true when the text may be shown to the user
     */
    public boolean canViewHiddenContent(UserIdentity user, UUID authorUserId) {
        return seesHiddenContent(user)
                || user != null && user.userId() != null && user.userId().equals(authorUserId);
    }

    /**
     * Tells whether moderation hides the post from the user, even its author.
     *
     * @param post post entity
     * @param user current user identity
     * @return true if the hidden state keeps the user from seeing the post
     */
    public boolean hidesFrom(PostEntity post, UserIdentity user) {
        return STATUS_HIDDEN.equalsIgnoreCase(post.getStatus()) && !seesHiddenContent(user);
    }

    /**
     * Single rule for editing moderated content: 404 inside a post the user
     * cannot open, 409 otherwise.
     *
     * @param post post that contains the content
     * @param moderated whether moderation keeps this user from editing the content
     * @param user user identity, enriched with the effective role
     */
    public void requireEditable(PostEntity post, boolean moderated, UserIdentity user) {
        if (hidesFrom(post, user)) {
            throw CommunityException.notFound("Publicacion no encontrada o no visible");
        }
        if (moderated) {
            throw CommunityException.conflict("El contenido fue ocultado por moderacion y no puede editarse");
        }
    }

    private boolean canViewActivePost(PostEntity post, UserIdentity user) {
        if (user == null) {
            return false;
        }
        boolean author = user.userId() != null && user.userId().equals(post.getAuthorUserId());
        if (hidesFrom(post, user)) {
            return false;
        }
        if (!CHALLENGE_RESOLUTION.equalsIgnoreCase(post.getPostType())) {
            return true;
        }
        final CohortCommunityEntity community = cohortRepository.findByCohortId(post.getCohortId()).orElse(null);
        if (community == null) {
            return false;
        }
        organizationPolicy.requirePersonOwns(user, community.getOrganizationId());
        // D18: a student moderator is not a teacher here, as in the feed rule.
        return author || user.isStaffOrAdmin() || community.isReadOnly()
                || (post.getChallengeId() != null
                        && releaseService.isReleased(post.getCohortId(), post.getChallengeId()));
    }
}
