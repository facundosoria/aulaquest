package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptClose;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptClosePort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionScope;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionState;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AttemptNotActiveException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SessionExpiredException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SessionRevokedException;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionEntity;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Set;

/**
 * The single place that decides if a session may do an operation (SES-005,
 * SES-011). After a close, Git and AI stop at once and pending activity is
 * accepted only during the grace. The checks run in the order of the errors.
 */
@Component
public class SessionAccessPolicy {

    /** Attempts of the students. */
    private final AttemptJpaRepository attempts;

    /** Close of the attempts: the real read side; the write side is HU-25 and HU-26. */
    private final AttemptClosePort closes;

    /** Module configuration. */
    private final AssessmentProperties properties;

    /** Decides whether a pending deadline claim may mint a Git proof after the cutoff. */
    private final DeadlineUploadClaimService deadlineClaims;

    /**
     * Creates the policy.
     * @param attemptRepository attempts of the students
     * @param closePort close of the attempts
     * @param assessmentProperties module configuration
     * @param deadlineClaimService pending claims for the Git challenge
     */
    public SessionAccessPolicy(AttemptJpaRepository attemptRepository, AttemptClosePort closePort,
            AssessmentProperties assessmentProperties, DeadlineUploadClaimService deadlineClaimService) {
        this.attempts = attemptRepository;
        this.closes = closePort;
        this.properties = assessmentProperties;
        this.deadlineClaims = deadlineClaimService;
    }

    /**
     * Authorizes an ordinary Git challenge or, while a claim is pending,
     * authorizes proof issuance under the bounded SUBMIT path.
     * @param session the session the token belongs to
     * @param gatewayScopes the scopes the gateway propagated
     * @param now the moment of the request
     */
    public void authorizeGitChallenge(AssessmentSessionEntity session, Set<SessionScope> gatewayScopes, Instant now) {
        if (!deadlineClaims.canIssueGitProof(session.getAttemptId(), session.getId(), now)) {
            authorize(session, SessionScope.GIT, now);
            return;
        }
        requireDeadlineProofScopes(session, gatewayScopes);
        authorize(session, SessionScope.SUBMIT, now);
    }

    /**
     * Checks both stored scopes and the propagated SUBMIT scope.
     * The caller already checked the propagated GIT scope.
     * @param session the session the token belongs to
     * @param gatewayScopes the scopes the gateway propagated
     */
    private static void requireDeadlineProofScopes(AssessmentSessionEntity session, Set<SessionScope> gatewayScopes) {
        if (!gatewayScopes.contains(SessionScope.SUBMIT)
                || !session.scopeSet().contains(SessionScope.SUBMIT)
                || !session.scopeSet().contains(SessionScope.GIT)) {
            throw new AssessmentAccessDeniedException();
        }
    }

    /**
     * Authorizes an operation, or throws the error the client must see.
     * @param session the session the token belongs to
     * @param scope the permission needed, or null (renewal, logout)
     * @param now the moment of the request
     */
    public void authorize(AssessmentSessionEntity session, SessionScope scope, Instant now) {
        if (session.getState() == SessionState.REVOKED) {
            throw new SessionRevokedException(session.getEndReason());
        }
        if (session.getState() == SessionState.ENDED) {
            requireFlushingIngestion(session, scope, now);
            return;
        }
        if (session.getState().isTerminal() || !now.isBefore(session.getTokenExpiresAt())) {
            throw new SessionExpiredException();
        }
        if (scope != null && !session.scopeSet().contains(scope)) {
            throw new AssessmentAccessDeniedException();
        }
        AttemptEntity attempt = attempts.findById(session.getAttemptId()).orElseThrow(AttemptNotActiveException::new);
        closes.closeOf(attempt).ifPresent(close -> requireOpenForPendingActivity(close, scope, now));
    }

    private void requireFlushingIngestion(AssessmentSessionEntity session, SessionScope scope, Instant now) {
        Instant endedAt = session.getEndedAt();
        if (scope != SessionScope.INGEST || endedAt == null
                || !now.isBefore(endedAt.plus(properties.session().flushGrace()))) {
            throw new SessionExpiredException();
        }
        if (!session.scopeSet().contains(scope)) {
            throw new AssessmentAccessDeniedException();
        }
    }

    private void requireOpenForPendingActivity(AttemptClose close, SessionScope scope, Instant now) {
        if (!now.isBefore(close.closedAt().plus(properties.session().flushGrace()))) {
            throw new SessionExpiredException();
        }
        if (scope == SessionScope.GIT || scope == SessionScope.AI) {
            throw new AttemptNotActiveException();
        }
    }
}
