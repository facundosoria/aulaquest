package ar.edu.utn.frc.tup.p4.community.moderation.services;

import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortAccessGuard;
import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortPermission;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ContentStateChange;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ModerationAction;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ModerationAuthorization;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportTargetType;
import ar.edu.utn.frc.tup.p4.community.moderation.entities.ModerationAuditLogEntity;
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
 * Owns the CLOSE, REOPEN, LOCK and UNLOCK transitions of a post. Closing and
 * reopening need {@code CLOSE_QUESTIONS}; locking and unlocking need
 * {@code LOCK_POSTS}, which the D8 matrix gives to staff only.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class PostStatusStateService {

    /** Error message when the post is missing or deleted. */
    private static final String NOT_FOUND_POST = "Publicacion no encontrada";

    /** Status of a post that accepts answers. */
    private static final String STATUS_OPEN = "OPEN";

    /** Status of a post closed by a moderator. */
    private static final String STATUS_CLOSED = "CLOSED";

    /** Status of a post locked against any interaction. */
    private static final String STATUS_LOCKED = "LOCKED";

    /** Audit details field holding the status. */
    private static final String STATUS_FIELD = "status";

    /** Post JPA repository. */
    private final PostJpaRepository posts;

    /** Cohort access guard checking membership and permissions. */
    private final CohortAccessGuard accessGuard;

    /** Cohort permission service with the D8 matrix and read-only checks. */
    private final CohortPermissionService permissionService;

    /** Audit service, source of the status a lock has to be undone to. */
    private final ModerationAuditService auditService;

    /**
     * Constructs the service with its collaborators.
     *
     * @param pPosts post JPA repository
     * @param pAccessGuard cohort access guard
     * @param pPermissionService cohort permission service
     * @param pAuditService moderation audit service
     */
    public PostStatusStateService(final PostJpaRepository pPosts,
                                  final CohortAccessGuard pAccessGuard,
                                  final CohortPermissionService pPermissionService,
                                  final ModerationAuditService pAuditService) {
        this.posts = pPosts;
        this.accessGuard = pAccessGuard;
        this.permissionService = pPermissionService;
        this.auditService = pAuditService;
    }

    /**
     * Authorizes the moderator to apply a status transition. It reads the post
     * without locking it and runs with no transaction open, because resolving
     * the cohort role may call tpi-course.
     *
     * @param postId post to change
     * @param action CLOSE, REOPEN, LOCK or UNLOCK
     * @param caller gateway identity of the moderator
     * @return the cohort the moderator was authorized against and the role held in it
     */
    public ModerationAuthorization authorize(final UUID postId, final ModerationAction action,
                                             final GatewayPrincipal caller) {
        final PostEntity post = posts.findById(postId)
                .filter(existing -> !existing.isDeleted())
                .orElseThrow(() -> CommunityException.notFound(NOT_FOUND_POST));
        accessGuard.require(post.getCohortId(), caller, requiredPermission(action));
        permissionService.checkCommunityNotReadOnly(post.getCohortId());
        return new ModerationAuthorization(post.getCohortId(),
                permissionService.resolveRole(post.getCohortId(), UserIdentity.from(caller)));
    }

    /**
     * Applies a status transition to a post, locking it first and checking
     * again that it keeps the authorized cohort and that the cohort is not read
     * only. It rejects the transitions its current status does not allow: CLOSE
     * needs an open post, REOPEN a closed one, LOCK an open or closed one and
     * UNLOCK a locked one.
     *
     * @param postId post to change
     * @param action CLOSE, REOPEN, LOCK or UNLOCK
     * @param authorization cohort and role resolved by {@link #authorize}
     * @return what the action changed on the post
     */
    @Transactional
    public ContentStateChange apply(final UUID postId, final ModerationAction action,
                                    final ModerationAuthorization authorization) {
        final PostEntity post = posts.findByIdForUpdate(postId)
                .filter(existing -> !existing.isDeleted())
                .orElseThrow(() -> CommunityException.notFound(NOT_FOUND_POST));
        CohortPermissionService.requireSameCohort(authorization.cohortId(), post.getCohortId());
        permissionService.checkCommunityNotReadOnly(authorization.cohortId());

        final String before = post.getStatus();
        final String after = nextStatus(post, action);
        post.setStatus(after);
        post.setUpdatedAt(Instant.now());
        posts.save(post);

        return new ContentStateChange(ReportTargetType.POST, postId, post.getCohortId(),
                post.getAuthorUserId(), authorization.role(), false,
                Map.of(STATUS_FIELD, before), Map.of(STATUS_FIELD, after), null);
    }

    private static CohortPermission requiredPermission(final ModerationAction action) {
        return switch (action) {
            case CLOSE, REOPEN -> CohortPermission.CLOSE_QUESTIONS;
            case LOCK, UNLOCK -> CohortPermission.LOCK_POSTS;
            default -> throw new IllegalArgumentException("Not a post status action: " + action);
        };
    }

    private String nextStatus(final PostEntity post, final ModerationAction action) {
        final String status = post.getStatus();
        return switch (action) {
            case CLOSE -> requireStatus(status, STATUS_OPEN, STATUS_CLOSED,
                    "Solo se puede cerrar una publicacion abierta");
            case REOPEN -> requireStatus(status, STATUS_CLOSED, STATUS_OPEN,
                    "Solo se puede reabrir una publicacion cerrada");
            case LOCK -> {
                if (!STATUS_OPEN.equals(status) && !STATUS_CLOSED.equals(status)) {
                    throw CommunityException.conflict("Solo se puede bloquear una publicacion abierta o cerrada");
                }
                yield STATUS_LOCKED;
            }
            case UNLOCK -> {
                if (!STATUS_LOCKED.equals(status)) {
                    throw CommunityException.conflict("Solo se puede desbloquear una publicacion bloqueada");
                }
                yield auditService.previousStatusBefore(ReportTargetType.POST.name(), post.getId(),
                        ModerationAuditLogEntity.ACTION_LOCK_POST, STATUS_OPEN);
            }
            default -> throw new IllegalArgumentException("Not a post status action: " + action);
        };
    }

    private static String requireStatus(final String current, final String required, final String next,
                                        final String conflictMessage) {
        if (!required.equals(current)) {
            throw CommunityException.conflict(conflictMessage);
        }
        return next;
    }
}
