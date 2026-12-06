package ar.edu.utn.frc.tup.p4.community.moderation.services;

import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ModerationAction;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ModerationAuthorization;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportTargetType;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ModerationActionRequest;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ModerationActionResponse;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Entry point of the moderation actions: validates the request, authorizes
 * the moderator in the cohort of the content and hands the action to
 * {@link ModerationActionApplier}, which hides or restores content, marks a
 * duplicate, toggles the featured state or moves the status, audits it, closes
 * the linked report and notifies the author in one transaction. Authorizing may
 * call tpi-course, so it runs here with no transaction open: the write
 * transaction, and the row locks it takes, only start once the role is known.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class ContentModerationService {

    /** Hidden state transitions of posts, answers and comments. */
    private final ContentHiddenStateService contentHiddenStateService;

    /** Duplicate marking of questions. */
    private final PostDuplicateStateService postDuplicateStateService;

    /** Featured state transitions of posts. */
    private final PostFeatureStateService postFeatureStateService;

    /** Close, reopen, lock and unlock transitions of posts. */
    private final PostStatusStateService postStatusStateService;

    /** Writes the authorized action in one transaction. */
    private final ModerationActionApplier applier;

    /** Keeps a student moderator off content they cannot open. */
    private final ReportTargetCohorts targets;

    /** Resolves the caller's cohort role before any permission check. */
    private final CohortPermissionService permissionService;

    /**
     * Creates the service on top of its moderation collaborators.
     *
     * @param pContentHiddenStateService hidden state transition service
     * @param pPostDuplicateStateService duplicate marking service
     * @param pPostFeatureStateService featured state transition service
     * @param pPostStatusStateService close, reopen, lock and unlock service
     * @param pApplier transactional writer of the authorized action
     * @param pTargets read rules of the moderated content
     * @param pPermissionService resolver of the cohort role
     */
    public ContentModerationService(final ContentHiddenStateService pContentHiddenStateService,
                                     final PostDuplicateStateService pPostDuplicateStateService,
                                     final PostFeatureStateService pPostFeatureStateService,
                                     final PostStatusStateService pPostStatusStateService,
                                     final ModerationActionApplier pApplier,
                                     final ReportTargetCohorts pTargets,
                                     final CohortPermissionService pPermissionService) {
        this.contentHiddenStateService = pContentHiddenStateService;
        this.postDuplicateStateService = pPostDuplicateStateService;
        this.postFeatureStateService = pPostFeatureStateService;
        this.postStatusStateService = pPostStatusStateService;
        this.applier = pApplier;
        this.targets = pTargets;
        this.permissionService = pPermissionService;
    }

    /**
     * Hides or restores a post, an answer or a comment, marks a post as a
     * duplicate of another one, or toggles its featured state. When the payload
     * carries a report id, that report is closed with the same reason as the
     * resolution notes, in the same transaction: RESOLVED for a hide, duplicate
     * or feature, DISMISSED for a restore.
     *
     * @param targetType kind of content being moderated
     * @param targetId identifier of the content being moderated
     * @param request action, reason and optional linked report
     * @param caller gateway identity
     * @return the moderated content and the outcome for the caller
     */
    public ModerationActionResponse moderate(final ReportTargetType targetType, final UUID targetId,
                                             final ModerationActionRequest request,
                                             final GatewayPrincipal caller) {
        validateRequest(targetType, request);
        requireOpenToStudentModerator(targetType, targetId, caller);
        final ModerationAuthorization authorization = switch (request.action()) {
            case DUPLICATE -> postDuplicateStateService.authorize(targetId, caller);
            case FEATURE -> postFeatureStateService.authorize(targetId, caller);
            case CLOSE, REOPEN, LOCK, UNLOCK -> postStatusStateService.authorize(targetId, request.action(), caller);
            default -> contentHiddenStateService.authorize(targetType, targetId, caller);
        };
        return applier.apply(targetType, targetId, request, caller, authorization);
    }

    // Staff read everything; a student moderator acts only on content they can open (D18). It runs before
    // authorization, so a staff-only action on content they cannot open is a 404, not a 403 that confirms it.
    private void requireOpenToStudentModerator(final ReportTargetType targetType, final UUID targetId,
                                               final GatewayPrincipal caller) {
        final UserIdentity user = UserIdentity.from(caller);
        if (user.bypassesCohortMembership()) {
            return;
        }
        targets.postOf(targetType, targetId).ifPresent(post -> {
            final CommunityRole role = permissionService.resolveRole(post.getCohortId(), user);
            if (role == CommunityRole.STUDENT_MODERATOR) {
                targets.requireOpenTo(targetType, targetId, user.withRole(role.name()));
            }
        });
    }

    private void validateRequest(final ReportTargetType targetType, final ModerationActionRequest request) {
        if (request == null) {
            throw CommunityException.validationFailed("request must not be null");
        }
        if (request.action() == null) {
            throw CommunityException.validationFailed("action es obligatoria");
        }
        if (request.action().requiresReason() && (request.reason() == null || request.reason().isBlank())) {
            throw CommunityException.validationFailed("reason es obligatorio para " + request.action());
        }
        if (request.action() == ModerationAction.DUPLICATE && request.canonicalPostId() == null) {
            throw CommunityException.validationFailed("canonical_post_id es obligatorio para DUPLICATE");
        }
        if (request.action() == ModerationAction.DUPLICATE && targetType != ReportTargetType.POST) {
            throw CommunityException.validationFailed("DUPLICATE solo aplica a preguntas");
        }
        if (request.action() == ModerationAction.FEATURE && targetType != ReportTargetType.POST) {
            throw CommunityException.validationFailed("FEATURE solo aplica a preguntas");
        }
        if (isPostStatusAction(request.action()) && targetType != ReportTargetType.POST) {
            throw CommunityException.validationFailed(request.action() + " solo aplica a publicaciones");
        }
    }

    private static boolean isPostStatusAction(final ModerationAction action) {
        return action == ModerationAction.CLOSE || action == ModerationAction.REOPEN
                || action == ModerationAction.LOCK || action == ModerationAction.UNLOCK;
    }
}
