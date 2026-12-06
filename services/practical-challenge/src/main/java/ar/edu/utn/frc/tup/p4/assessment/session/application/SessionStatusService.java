package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptClose;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptClosePort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptDeadlinePort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionEntity;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.SessionStore;
import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.SessionLifecycleStatusResponse;
import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.SessionStatusResponse;
import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.AssessmentSubmitResponse;
import ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.services.AttemptOwnership;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

/**
 * Tells a student the state of the session of their attempt (SES-008, SES-011).
 * It only reads: it never changes the session, the attempt or its deadline.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class SessionStatusService {

    /** Attempts of the students. */
    private final AttemptJpaRepository attempts;

    /** Sessions. */
    private final SessionStore sessions;

    /** Deadline of the attempts. */
    private final AttemptDeadlinePort deadlines;

    /** Close of the attempts. */
    private final AttemptClosePort closes;

    /** Module configuration. */
    private final AssessmentProperties properties;

    /** Time source. */
    private final Clock clock;

    /** Activation lifecycle projections. */
    private final AttemptActivationService activation;

    /** Deadline upload window of an opted-in desktop (SES-019). */
    private final DeadlineUploadClaimService deadlineUploads;

    /** Organization ownership for attempt session status. */
    private OrganizationAccess organizationAccess;

    /**
     * Wires organization checks for attempt session status.
     * @param access organization ownership policy
     */
    @Autowired(required = false)
    public void setOrganizationAccess(OrganizationAccess access) {
        this.organizationAccess = access;
    }

    /**
     * Reads the status of an attempt of the caller.
     * @param attemptId the attempt
     * @param callerId the student asking
     * @return the status
     */
    @Transactional(readOnly = true)
    public SessionStatusResponse statusOf(String attemptId, String callerId) {
        AttemptEntity attempt = attempts.findById(attemptId)
                .orElseThrow(() -> organizationAccess != null && organizationAccess.isMultiOrgMode()
                        ? new ResourceNotFoundException() : new AssessmentAccessDeniedException());
        if (organizationAccess != null) {
            organizationAccess.requireAttempt(attempt);
        }
        if (!AttemptOwnership.isOwner(attempt, callerId)) {
            throw new AssessmentAccessDeniedException();
        }
        Optional<AssessmentSessionEntity> session = sessions.latestOf(attemptId);
        Optional<AssessmentSessionEntity> active = session.filter(AssessmentSessionEntity::isActive);
        Optional<AttemptClose> close = closes.closeOf(attempt);
        boolean pendingActivation = attempt.requiresActivation() && !attempt.isActivated();
        return new SessionStatusResponse(
                session.map(found -> found.getState().name()).orElse("NONE"),
                active.map(found -> found.getLiveness().name()).orElse(null),
                active.map(AssessmentSessionEntity::getLastSignalAt).orElse(null),
                pendingActivation ? null : deadlines.deadlineOf(attempt).orElse(null),
                close.map(AttemptClose::closedAt).orElse(null),
                close.map(found -> found.reason().name()).orElse(null),
                close.map(found -> found.closedAt().plus(properties.session().flushGrace()))
                        .filter(clock.instant()::isBefore).orElse(null),
                workspaceStatusOf(attempt),
                true,
                attempt.requiresActivation(),
                activation.activationState(attempt),
                attempt.getActivatedAt(),
                attempt.getActivationDeadline(),
                activation.preparationDeadlineAt(attempt),
                activation.technicalDeadlineAt(attempt),
                activation.workspaceReadyAt(attempt),
                attempt.getTechnicalAbortedAt(),
                attempt.getTechnicalAbortReason(),
                attempt.getCleanupState(),
                attempt.getCleanupReason(),
                attempt.acceptsLateDelivery());
    }

    /**
     * Reads the lifecycle of an attempt with the already authenticated session, a
     * read that also works once the session is revoked so a terminal technical
     * abort can show its reason and cleanup state.
     * @param sessionId the session of the token
     * @param attemptId the attempt of the token
     * @return the lifecycle status
     * @throws AssessmentAccessDeniedException when the session or attempt does not exist
     */
    @Transactional(readOnly = true)
    public SessionLifecycleStatusResponse lifecycleOf(java.util.UUID sessionId, String attemptId) {
        AssessmentSessionEntity session = sessions.findById(sessionId)
                .orElseThrow(AssessmentAccessDeniedException::new);
        AttemptEntity attempt = attempts.findById(attemptId)
                .orElseThrow(AssessmentAccessDeniedException::new);
        if (!attemptId.equals(session.getAttemptId())
                || !java.util.Objects.equals(attempt.getStudentId(), session.getStudentId())) {
            throw new AssessmentAccessDeniedException();
        }
        if (organizationAccess != null) {
            organizationAccess.requireAttempt(attempt);
        }
        Optional<AttemptClose> close = closes.closeOf(attempt);
        Instant now = clock.instant();
        boolean pendingActivation = attempt.requiresActivation() && !attempt.isActivated();
        return new SessionLifecycleStatusResponse(session.getId(), attemptId, session.getState().name(),
                session.isActive() ? session.getLiveness().name() : null, session.getLastSignalAt(),
                properties.session().heartbeatIntervalSec(), session.getTokenExpiresAt(),
                workspaceStatusOf(attempt), activation.workspaceReadyAt(attempt), true,
                attempt.requiresActivation(), activation.activationState(attempt), attempt.getActivatedAt(),
                attempt.getActivationDeadline(), pendingActivation ? null : deadlines.deadlineOf(attempt).orElse(null),
                activation.preparationDeadlineAt(attempt), activation.technicalDeadlineAt(attempt),
                attempt.getAbsoluteDeadline(), attempt.getTechnicalAbortedAt(), attempt.getTechnicalAbortReason(),
                attempt.getCleanupState(), attempt.getCleanupReason(),
                close.map(AttemptClose::closedAt).orElse(null),
                close.map(found -> found.reason().name()).orElse(null),
                close.map(found -> found.closedAt().plus(properties.session().flushGrace()))
                        .filter(now::isBefore).orElse(null),
                attempt.acceptsLateDelivery(),
                deadlineUploads.lifecycleUploadUntilOf(attempt, session).orElse(null),
                submissionOf(attempt));
    }

    /**
     * Reads the persisted freeze of the attempt as the submit route reports it. An attempt that is not frozen
     * has no receipt, and a receipt is only ever read from the stored row: an upload or a successful HTTP call
     * is not evidence that the server produced one.
     * @param attempt the attempt
     * @return the receipt, or null while the attempt is not frozen
     */
    private static AssessmentSubmitResponse submissionOf(AttemptEntity attempt) {
        Instant frozenAt = attempt.getSubmissionDatetime();
        if (frozenAt == null) {
            return null;
        }
        boolean late = attempt.getDeadline() != null && frozenAt.isAfter(attempt.getDeadline());
        String mode = attempt.isFrozenByDeadline() ? AssessmentSubmitResult.MODE_AUTO_DEADLINE
                : AssessmentSubmitResult.MODE_MANUAL;
        return new AssessmentSubmitResponse(attempt.getId(), attempt.getSubmittedSha(), mode, frozenAt, true, null,
                null, late);
    }

    /**
     * Reports the phase of the student workspace. The data plane is gated by the
     * row: a non-READY row is reported as it is, and a READY row (every row that
     * predates the phase is READY) reports READY.
     * @param attempt the attempt
     * @return the phase of the workspace
     */
    private ProvisioningStatus workspaceStatusOf(AttemptEntity attempt) {
        return attempt.getProvisioningStatus() == null ? ProvisioningStatus.READY : attempt.getProvisioningStatus();
    }
}
