package ar.edu.utn.frc.tup.p4.community.moderation.services;

import ar.edu.utn.frc.tup.p4.community.integration.kafka.CommunityEventPublisher;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.CommunityEventTarget;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.CommunityEventTargetType;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ContentStateChange;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ModerationAction;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ModerationAuditEntry;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ModerationAuthorization;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportStatus;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportTargetType;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ModerationActionRequest;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ModerationActionResponse;
import ar.edu.utn.frc.tup.p4.community.moderation.entities.ModerationAuditLogEntity;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Applies authorized moderation, audit and report resolution atomically.
 * Notifies other human authors with action and reason, except for FEATURE.
 * Remote authorization completes before this transaction opens.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class ModerationActionApplier {

    /** Hidden state transitions of posts, answers and comments. */
    private final ContentHiddenStateService contentHiddenStateService;

    /** Duplicate marking of questions. */
    private final PostDuplicateStateService postDuplicateStateService;

    /** Featured state transitions of posts. */
    private final PostFeatureStateService postFeatureStateService;

    /** Close, reopen, lock and unlock transitions of posts. */
    private final PostStatusStateService postStatusStateService;

    /** Moderation audit service recording every action. */
    private final ModerationAuditService moderationAuditService;

    /** Moderation tray service closing the report linked to an action. */
    private final ReportModerationService reportModerationService;

    /** Community event publisher notifying the author of hidden content. */
    private final CommunityEventPublisher eventPublisher;

    /**
     * Creates the applier on top of its moderation collaborators.
     *
     * @param pContentHiddenStateService hidden state transition service
     * @param pPostDuplicateStateService duplicate marking service
     * @param pPostFeatureStateService featured state transition service
     * @param pPostStatusStateService close, reopen, lock and unlock service
     * @param pModerationAuditService moderation audit service
     * @param pReportModerationService moderation tray service
     * @param pEventPublisher community event publisher
     */
    public ModerationActionApplier(final ContentHiddenStateService pContentHiddenStateService,
                                   final PostDuplicateStateService pPostDuplicateStateService,
                                   final PostFeatureStateService pPostFeatureStateService,
                                   final PostStatusStateService pPostStatusStateService,
                                   final ModerationAuditService pModerationAuditService,
                                   final ReportModerationService pReportModerationService,
                                   final CommunityEventPublisher pEventPublisher) {
        this.contentHiddenStateService = pContentHiddenStateService;
        this.postDuplicateStateService = pPostDuplicateStateService;
        this.postFeatureStateService = pPostFeatureStateService;
        this.postStatusStateService = pPostStatusStateService;
        this.moderationAuditService = pModerationAuditService;
        this.reportModerationService = pReportModerationService;
        this.eventPublisher = pEventPublisher;
    }

    /**
     * Applies a validated and authorized moderation action in one transaction.
     * When the payload carries a report id, that report is closed with the same
     * reason as the resolution notes: RESOLVED for a hide, duplicate or
     * feature, DISMISSED for a restore.
     *
     * @param targetType kind of content being moderated
     * @param targetId identifier of the content being moderated
     * @param request validated action, reason and optional linked report
     * @param caller gateway identity
     * @param authorization cohort and role the moderator was authorized with
     * @return the moderated content and the outcome for the caller
     */
    @Transactional
    public ModerationActionResponse apply(final ReportTargetType targetType, final UUID targetId,
                                          final ModerationActionRequest request, final GatewayPrincipal caller,
                                          final ModerationAuthorization authorization) {
        // A reversible action may come without a reason: the audit records a generic one.
        final String reason = request.reasonOrDefault();
        final boolean restoring = request.action() == ModerationAction.RESTORE;

        final ContentStateChange change = switch (request.action()) {
            case DUPLICATE -> postDuplicateStateService.markDuplicate(
                    targetId, request.canonicalPostId(), authorization);
            case FEATURE -> postFeatureStateService.toggleFeature(targetId, authorization);
            case CLOSE, REOPEN, LOCK, UNLOCK -> postStatusStateService.apply(
                    targetId, request.action(), authorization);
            default -> contentHiddenStateService.apply(targetType, targetId, request.action(), authorization);
        };
        moderationAuditService.recordAudit(new ModerationAuditEntry(
                change.cohortId(),
                UserIdentity.from(caller),
                change.role(),
                auditAction(request.action()),
                targetType.name(),
                targetId,
                reason,
                change.before(),
                change.after()));

        final String reportStatus = request.reportId() == null
                ? null
                : reportModerationService.resolveFromModeration(
                        request.reportId(), targetType, targetId, authorization, reason,
                        restoring ? ReportStatus.DISMISSED : ReportStatus.RESOLVED, caller);
        // Agent notes have no author, so nobody is notified when they are hidden.
        final boolean shouldNotify = request.action() != ModerationAction.FEATURE
                && change.authorUserId() != null
                && !change.authorUserId().equals(caller.userId());
        if (shouldNotify) {
            eventPublisher.contentModerated(
                    new CommunityEventTarget(change.cohortId(),
                            CommunityEventTargetType.valueOf(targetType.name()),
                            targetId,
                            change.authorUserId(),
                            change.postTitle()),
                    request.action().name(),
                    reason);
        }

        return new ModerationActionResponse(targetType.name(), targetId, request.action().name(),
                change.hidden(), request.reportId(), reportStatus);
    }

    private String auditAction(final ModerationAction action) {
        return switch (action) {
            case HIDE -> ModerationAuditLogEntity.ACTION_HIDE_CONTENT;
            case RESTORE -> ModerationAuditLogEntity.ACTION_RESTORE_CONTENT;
            case DUPLICATE -> ModerationAuditLogEntity.ACTION_MARK_DUPLICATE;
            case FEATURE -> ModerationAuditLogEntity.ACTION_FEATURE_POST;
            case CLOSE -> ModerationAuditLogEntity.ACTION_CLOSE_POST;
            case REOPEN -> ModerationAuditLogEntity.ACTION_REOPEN_POST;
            case LOCK -> ModerationAuditLogEntity.ACTION_LOCK_POST;
            case UNLOCK -> ModerationAuditLogEntity.ACTION_UNLOCK_POST;
        };
    }
}
