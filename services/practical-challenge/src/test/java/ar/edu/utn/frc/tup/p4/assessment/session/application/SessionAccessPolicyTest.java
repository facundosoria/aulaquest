package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptClose;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptClosePort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionEndReason;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionLiveness;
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
import ar.edu.utn.frc.tup.p4.support.SessionPropertiesFixture;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SessionAccessPolicyTest {

    private static final Instant NOW = Instant.parse("2026-10-03T12:00:00Z");

    private static final Duration GRACE = Duration.ofMinutes(10);

    private final AttemptJpaRepository attempts = mock(AttemptJpaRepository.class);

    private final AttemptClosePort closes = mock(AttemptClosePort.class);

    private final DeadlineUploadClaimService claims = mock(DeadlineUploadClaimService.class);

    private final SessionAccessPolicy policy = new SessionAccessPolicy(attempts, closes, new AssessmentProperties(
            Duration.ofMinutes(5), "tpi-assessment", "env:X", 10, Duration.ofHours(1),
            new AssessmentProperties.Mock(false, Set.of(), Duration.ofHours(2)), SessionPropertiesFixture.defaults()),
            claims);

    @BeforeEach
    void setUp() {
        when(attempts.findById("attempt")).thenReturn(Optional.of(AttemptEntity.builder().id("attempt")
                .studentId("student").creationDatetime(NOW.minusSeconds(60)).build()));
        when(closes.closeOf(any())).thenReturn(Optional.empty());
    }

    private static AssessmentSessionEntity session(Set<SessionScope> scopes) {
        return AssessmentSessionEntity.builder().id(UUID.randomUUID()).attemptId("attempt").studentId("student")
                .activeAttemptId("attempt").state(SessionState.ACTIVE).liveness(SessionLiveness.ONLINE)
                .tokenExpiresAt(NOW.plusSeconds(3600))
                .scopes(AssessmentSessionEntity.joinScopes(scopes)).build();
    }

    private static AssessmentSessionEntity fullSession() {
        return session(EnumSet.allOf(SessionScope.class));
    }

    private void closedAt(Instant closedAt) {
        when(closes.closeOf(any())).thenReturn(Optional.of(new AttemptClose(closedAt, SessionEndReason.SUBMIT)));
    }

    private static SessionScope[] everyScopeAndNone() {
        return new SessionScope[] {null, SessionScope.INGEST, SessionScope.GIT, SessionScope.AI};
    }

    @Test
    void anOpenAttemptAllowsEveryScope() {
        for (SessionScope scope : everyScopeAndNone()) {
            assertThatCode(() -> policy.authorize(fullSession(), scope, NOW)).doesNotThrowAnyException();
        }
    }

    @Test
    void aRevokedSessionIsRefusedAndGetsNoGrace() {
        AssessmentSessionEntity session = fullSession();
        session.revoke(SessionEndReason.LOGOUT, "student", NOW);
        closedAt(NOW.minusSeconds(1));

        for (SessionScope scope : everyScopeAndNone()) {
            assertThatThrownBy(() -> policy.authorize(session, scope, NOW)).isInstanceOf(SessionRevokedException.class);
        }
    }

    @Test
    void anEndedExpiredOrTokenExpiredSessionIsExpired() {
        AssessmentSessionEntity ended = fullSession();
        ended.end(SessionEndReason.SUBMIT, NOW.minus(Duration.ofMinutes(11)));
        AssessmentSessionEntity expired = fullSession();
        expired.expire(NOW);

        assertThatThrownBy(() -> policy.authorize(ended, SessionScope.INGEST, NOW))
                .isInstanceOf(SessionExpiredException.class);
        assertThatThrownBy(() -> policy.authorize(expired, null, NOW)).isInstanceOf(SessionExpiredException.class);
        AssessmentSessionEntity active = fullSession();
        assertThatThrownBy(() -> policy.authorize(active, SessionScope.INGEST, active.getTokenExpiresAt()))
                .isInstanceOf(SessionExpiredException.class);
    }

    @Test
    void onlyIngestionMayUseAnEndedSessionDuringFlushGrace() {
        AssessmentSessionEntity ended = fullSession();
        ended.end(SessionEndReason.SUBMIT, NOW);

        assertThatCode(() -> policy.authorize(ended, SessionScope.INGEST, NOW.plusSeconds(599)))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> policy.authorize(ended, SessionScope.INGEST, NOW.plus(Duration.ofMinutes(10))))
                .isInstanceOf(SessionExpiredException.class);
        assertThatThrownBy(() -> policy.authorize(ended, SessionScope.GIT, NOW.plusSeconds(599)))
                .isInstanceOf(SessionExpiredException.class);
    }

    @Test
    void aMissingScopeIsAccessDeniedBeforeTheCloseIsLooked() {
        closedAt(NOW.minusSeconds(1));

        assertThatThrownBy(() -> policy.authorize(session(EnumSet.of(SessionScope.INGEST)), SessionScope.AI, NOW))
                .isInstanceOf(AssessmentAccessDeniedException.class);
    }

    @Test
    void insideTheGraceOnlyPendingActivityAndNoScopeOperationsAreAccepted() {
        closedAt(NOW.minusSeconds(60));

        assertThatCode(() -> policy.authorize(fullSession(), SessionScope.INGEST, NOW)).doesNotThrowAnyException();
        assertThatCode(() -> policy.authorize(fullSession(), null, NOW)).doesNotThrowAnyException();
        assertThatThrownBy(() -> policy.authorize(fullSession(), SessionScope.GIT, NOW))
                .isInstanceOf(AttemptNotActiveException.class);
        assertThatThrownBy(() -> policy.authorize(fullSession(), SessionScope.AI, NOW))
                .isInstanceOf(AttemptNotActiveException.class);
    }

    @Test
    void theGraceEndsExactlyTenMinutesAfterTheClose() {
        closedAt(NOW.minus(GRACE).plusMillis(1));
        assertThatCode(() -> policy.authorize(fullSession(), SessionScope.INGEST, NOW)).doesNotThrowAnyException();

        closedAt(NOW.minus(GRACE));
        for (SessionScope scope : everyScopeAndNone()) {
            assertThatThrownBy(() -> policy.authorize(fullSession(), scope, NOW))
                    .isInstanceOf(SessionExpiredException.class);
        }
    }

    @Test
    void anUnknownAttemptIsNotActive() {
        when(attempts.findById("attempt")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> policy.authorize(fullSession(), SessionScope.INGEST, NOW))
                .isInstanceOf(AttemptNotActiveException.class);
    }

    @Test
    void aPendingDeadlineClaimMovesTheGitChallengeToTheSubmitPath() {
        AssessmentSessionEntity session = fullSession();
        when(claims.canIssueGitProof("attempt", session.getId(), NOW)).thenReturn(true);
        closedAt(NOW.minusSeconds(60));

        assertThatCode(() -> policy.authorizeGitChallenge(session, EnumSet.allOf(SessionScope.class), NOW))
                .doesNotThrowAnyException();
    }

    @Test
    void theGitChallengeIsTheOrdinaryGitAuthorizationWithoutAPendingClaim() {
        closedAt(NOW.minusSeconds(60));

        assertThatThrownBy(() -> policy.authorizeGitChallenge(fullSession(), EnumSet.allOf(SessionScope.class), NOW))
                .isInstanceOf(AttemptNotActiveException.class);
    }

    @Test
    void aPendingClaimWithoutTheGatewaySubmitScopeIsAccessDenied() {
        AssessmentSessionEntity session = fullSession();
        when(claims.canIssueGitProof("attempt", session.getId(), NOW)).thenReturn(true);
        closedAt(NOW.minusSeconds(60));

        assertThatThrownBy(() -> policy.authorizeGitChallenge(session, EnumSet.of(SessionScope.GIT), NOW))
                .isInstanceOf(AssessmentAccessDeniedException.class);
    }

    @Test
    void aPendingClaimWithoutTheStoredSubmitScopeIsAccessDenied() {
        AssessmentSessionEntity session = session(EnumSet.of(SessionScope.INGEST, SessionScope.GIT));
        when(claims.canIssueGitProof("attempt", session.getId(), NOW)).thenReturn(true);

        assertThatThrownBy(() -> policy.authorizeGitChallenge(session, EnumSet.allOf(SessionScope.class), NOW))
                .isInstanceOf(AssessmentAccessDeniedException.class);
    }

    @Test
    void theSubmitPathOfTheChallengeEndsWithTheFlushGrace() {
        AssessmentSessionEntity session = fullSession();
        when(claims.canIssueGitProof("attempt", session.getId(), NOW)).thenReturn(true);
        closedAt(NOW.minus(GRACE));

        assertThatThrownBy(() -> policy.authorizeGitChallenge(session, EnumSet.allOf(SessionScope.class), NOW))
                .isInstanceOf(SessionExpiredException.class);
    }
}
