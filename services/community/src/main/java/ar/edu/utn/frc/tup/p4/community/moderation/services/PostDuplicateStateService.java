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
 * Marks a question as a duplicate of another one of the same cohort: loads the
 * question with a pessimistic write lock, authorizes the moderator against the
 * D8 matrix ({@code MARK_DUPLICATES}), validates the canonical question and
 * sets the {@code DUPLICATE} status together with the link to it. The change
 * it returns lets the caller audit it and notify the author.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class PostDuplicateStateService {

    /** Error message when the question is missing or deleted. */
    private static final String NOT_FOUND_POST = "Publicacion no encontrada";

    /** Post status of a question marked as duplicate. */
    private static final String STATUS_DUPLICATE = "DUPLICATE";

    /** Post status meaning the content was hidden by moderation. */
    private static final String STATUS_HIDDEN = "HIDDEN";

    /** Post type of the questions, the only kind that can be duplicated. */
    private static final String TYPE_QUESTION = "QUESTION";

    /** Audit details field carrying the post status. */
    private static final String STATUS_FIELD = "status";

    /** Audit details field carrying the canonical question. */
    private static final String CANONICAL_FIELD = "canonical_post_id";

    /** Post JPA repository. */
    private final PostJpaRepository posts;

    /** Cohort access guard checking membership and permissions. */
    private final CohortAccessGuard accessGuard;

    /** Cohort permission service with the D8 matrix and read-only checks. */
    private final CohortPermissionService permissionService;

    /**
     * Creates the service on top of the post repository and the cohort
     * security collaborators.
     *
     * @param pPosts post JPA repository
     * @param pAccessGuard cohort access guard
     * @param pPermissionService cohort permission service
     */
    public PostDuplicateStateService(final PostJpaRepository pPosts, final CohortAccessGuard pAccessGuard,
                                     final CohortPermissionService pPermissionService) {
        this.posts = pPosts;
        this.accessGuard = pAccessGuard;
        this.permissionService = pPermissionService;
    }

    /**
     * Authorizes the moderator to mark a question as a duplicate. It reads the
     * question without locking it and runs with no transaction open, because
     * resolving the cohort role may call tpi-course. The moderator needs
     * {@code MARK_DUPLICATES} on the cohort and the cohort must not be read only.
     *
     * @param postId question to mark
     * @param caller gateway identity
     * @return the cohort the moderator was authorized against and the role held in it
     */
    public ModerationAuthorization authorize(final UUID postId, final GatewayPrincipal caller) {
        final PostEntity post = posts.findById(postId)
                .filter(existing -> !existing.isDeleted())
                .orElseThrow(() -> CommunityException.notFound(NOT_FOUND_POST));
        accessGuard.require(post.getCohortId(), caller, CohortPermission.MARK_DUPLICATES);
        permissionService.checkCommunityNotReadOnly(post.getCohortId());
        return new ModerationAuthorization(post.getCohortId(),
                permissionService.resolveRole(post.getCohortId(), UserIdentity.from(caller)));
    }

    /**
     * Marks a question as a duplicate of a canonical question, locking it first
     * and checking again that it keeps the authorized cohort and that the cohort
     * is not read only. A hidden or already duplicated question is a conflict; the
     * canonical question must exist, belong to the same cohort, differ from
     * the question and be neither hidden nor a duplicate itself.
     *
     * @param postId question to mark
     * @param canonicalPostId original question
     * @param authorization cohort and role resolved by {@link #authorize}
     * @return what the action changed on the question
     */
    @Transactional
    public ContentStateChange markDuplicate(final UUID postId, final UUID canonicalPostId,
                                            final ModerationAuthorization authorization) {
        final PostEntity post = posts.findByIdForUpdate(postId)
                .filter(existing -> !existing.isDeleted())
                .orElseThrow(() -> CommunityException.notFound(NOT_FOUND_POST));
        CohortPermissionService.requireSameCohort(authorization.cohortId(), post.getCohortId());
        permissionService.checkCommunityNotReadOnly(authorization.cohortId());

        if (STATUS_HIDDEN.equals(post.getStatus()) || STATUS_DUPLICATE.equals(post.getStatus())) {
            throw CommunityException.conflict("La publicacion esta oculta o ya esta marcada como duplicada");
        }
        if (!TYPE_QUESTION.equals(post.getPostType())) {
            throw CommunityException.validationFailed("Solo las preguntas pueden marcarse como duplicadas");
        }
        validateCanonical(post, canonicalPostId);

        final Map<String, Object> before = Map.of(STATUS_FIELD, post.getStatus());
        post.setStatus(STATUS_DUPLICATE);
        post.setCanonicalPostId(canonicalPostId);
        post.setUpdatedAt(Instant.now());
        posts.save(post);
        return new ContentStateChange(ReportTargetType.POST, postId, post.getCohortId(),
                post.getAuthorUserId(), authorization.role(), false, before,
                Map.of(STATUS_FIELD, STATUS_DUPLICATE, CANONICAL_FIELD, canonicalPostId.toString()),
                post.getTitle());
    }

    private void validateCanonical(final PostEntity post, final UUID canonicalPostId) {
        if (post.getId().equals(canonicalPostId)) {
            throw CommunityException.validationFailed("Una pregunta no puede ser duplicada de si misma");
        }
        final PostEntity canonical = posts.findById(canonicalPostId)
                .filter(existing -> !existing.isDeleted())
                .orElseThrow(() -> CommunityException.notFound("Pregunta original no encontrada"));
        if (!post.getCohortId().equals(canonical.getCohortId())) {
            throw CommunityException.validationFailed("La pregunta original debe ser de la misma cohorte");
        }
        if (!TYPE_QUESTION.equals(canonical.getPostType())
                || STATUS_DUPLICATE.equals(canonical.getStatus())
                || STATUS_HIDDEN.equals(canonical.getStatus())) {
            throw CommunityException.validationFailed(
                    "La pregunta original no puede ser una duplicada, estar oculta ni ser una resolucion");
        }
    }
}
