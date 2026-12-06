package ar.edu.utn.frc.tup.p4.community.moderation.services;

import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortAccessGuard;
import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortPermission;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ContentStateChange;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ModerationAuthorization;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportTargetType;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Owns the featured state of question posts in a cohort community.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class PostFeatureStateService {

    /** Error message when the post is missing or deleted. */
    private static final String NOT_FOUND_POST = "Publicacion no encontrada";

    /** Post status representing hidden content. */
    private static final String STATUS_HIDDEN = "HIDDEN";

    /** Post type representing question posts. */
    private static final String POST_TYPE_QUESTION = "QUESTION";

    /** Audit details field for is_featured flag. */
    private static final String IS_FEATURED_FIELD = "is_featured";

    /** Post JPA repository. */
    private final PostJpaRepository posts;

    /** Cohort access guard checking membership and permissions. */
    private final CohortAccessGuard accessGuard;

    /** Cohort permission service with the D8 matrix and read-only checks. */
    private final CohortPermissionService permissionService;

    /**
     * Constructs the service with required collaborators.
     *
     * @param pPosts post JPA repository
     * @param pAccessGuard cohort access guard
     * @param pPermissionService cohort permission service
     */
    public PostFeatureStateService(final PostJpaRepository pPosts,
                                   final CohortAccessGuard pAccessGuard,
                                   final CohortPermissionService pPermissionService) {
        this.posts = pPosts;
        this.accessGuard = pAccessGuard;
        this.permissionService = pPermissionService;
    }

    /**
     * Authorizes the moderator to feature a question post. It reads the post
     * without locking it and runs with no transaction open, because resolving
     * the cohort role may call tpi-course.
     *
     * @param postId identifier of the post to toggle
     * @param caller gateway principal of the moderator
     * @return the cohort the moderator was authorized against and the role held in it
     */
    public ModerationAuthorization authorize(final UUID postId, final GatewayPrincipal caller) {
        final PostEntity post = posts.findById(postId)
                .filter(existing -> !existing.isDeleted())
                .orElseThrow(() -> CommunityException.notFound(NOT_FOUND_POST));
        accessGuard.require(post.getCohortId(), caller, CohortPermission.FEATURE_POSTS);
        permissionService.checkCommunityNotReadOnly(post.getCohortId());
        return new ModerationAuthorization(post.getCohortId(),
                permissionService.resolveRole(post.getCohortId(), UserIdentity.from(caller)));
    }

    /**
     * Toggles the featured state of a question post, locking it first and
     * checking again that it keeps the authorized cohort and that the cohort is
     * not read only.
     *
     * @param postId identifier of the post to toggle
     * @param authorization cohort and role resolved by {@link #authorize}
     * @return what the action changed on the post
     */
    @Transactional
    public ContentStateChange toggleFeature(final UUID postId, final ModerationAuthorization authorization) {
        final PostEntity post = posts.findByIdForUpdate(postId)
                .filter(existing -> !existing.isDeleted())
                .orElseThrow(() -> CommunityException.notFound(NOT_FOUND_POST));
        CohortPermissionService.requireSameCohort(authorization.cohortId(), post.getCohortId());
        permissionService.checkCommunityNotReadOnly(authorization.cohortId());

        if (STATUS_HIDDEN.equals(post.getStatus())) {
            throw CommunityException.conflict("No se puede destacar una publicacion oculta");
        }
        if (!POST_TYPE_QUESTION.equals(post.getPostType())) {
            throw CommunityException.validationFailed("FEATURE solo aplica a preguntas");
        }

        final boolean before = post.isFeatured();
        final boolean after = !before;
        post.setFeatured(after);
        post.setUpdatedAt(Instant.now());
        posts.save(post);

        return new ContentStateChange(
                ReportTargetType.POST,
                postId,
                post.getCohortId(),
                post.getAuthorUserId(),
                authorization.role(),
                false,
                Map.of(IS_FEATURED_FIELD, before),
                Map.of(IS_FEATURED_FIELD, after),
                null);
    }
}
