package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptClosePort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptDeadlinePort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.ChallengeEnvironmentPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.EnvironmentEligibilityPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.GitRemotePort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionEndReason;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionLiveness;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SessionTokenInvalidException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionScope;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionState;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionEntity;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.SessionStore;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.support.MutableClock;
import ar.edu.utn.frc.tup.p4.support.SessionPropertiesFixture;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * SES-006: the renewal cap, with every port mocked and a fixed clock. A session
 * created with a fixed cap keeps clamping renewals even when the attempt currently
 * reports no deadline; an unlimited session renews against the token lifetime.
 */
class SessionTokenRefreshServiceTest {

    private static final Instant NOW = Instant.parse("2026-10-03T12:00:00Z");

    private final SessionStore sessions = mock(SessionStore.class);
    private final DeviceSignedRequestVerifier signedRequests = mock(DeviceSignedRequestVerifier.class);
    private final AssessmentAccessTokenIssuerPort accessTokens = mock(AssessmentAccessTokenIssuerPort.class);
    private final AttemptJpaRepository attempts = mock(AttemptJpaRepository.class);
    private final AttemptDeadlinePort deadlines = mock(AttemptDeadlinePort.class, org.mockito.Mockito.CALLS_REAL_METHODS);
    private final AttemptClosePort closes = mock(AttemptClosePort.class);
    private final SessionTokenRefreshService service = new SessionTokenRefreshService(sessions, signedRequests,
            accessTokens, attempts, new ExchangePorts(mock(EnvironmentEligibilityPort.class), deadlines, closes,
                    mock(ChallengeEnvironmentPort.class), mock(GitRemotePort.class)),
            new AssessmentProperties(Duration.ofMinutes(5), "tpi-assessment", "env:X", 10, Duration.ofHours(1),
                    new AssessmentProperties.Mock(false, Set.of(), Duration.ofHours(2)),
                    SessionPropertiesFixture.defaults()),
            new MutableClock(NOW));

    private AssessmentSessionEntity session(Instant totalDeadlineAt) {
        return AssessmentSessionEntity.builder().id(UUID.randomUUID()).attemptId("attempt-1")
                .studentId("student-1").activeAttemptId("attempt-1").state(SessionState.ACTIVE)
                .liveness(SessionLiveness.ONLINE).tokenExpiresAt(NOW.plusSeconds(600))
                .totalDeadlineAt(totalDeadlineAt)
                .scopes(AssessmentSessionEntity.joinScopes(EnumSet.allOf(SessionScope.class))).build();
    }

    private void stubRefresh(AssessmentSessionEntity session) {
        when(sessions.lockById(session.getId())).thenReturn(Optional.of(session));
        when(signedRequests.verify(any(), any(), any(), any())).thenReturn(NOW.minusSeconds(1));
        when(attempts.findById("attempt-1")).thenReturn(Optional.of(AttemptEntity.builder()
                .id("attempt-1").studentId("student-1").build()));
        when(accessTokens.issue(any(), any(), any())).thenAnswer(invocation -> new AssessmentAccessToken(
                "test-assessment-jwt", "Bearer", invocation.getArgument(2), "test-jti"));
    }

    @Test
    void aFixedCapClampsTheRenewalEvenWhenTheAttemptReportsNoDeadline() {
        Instant fixed = NOW.plus(Duration.ofMinutes(5));
        AssessmentSessionEntity session = session(fixed);
        stubRefresh(session);
        when(deadlines.deadlineOf(any())).thenReturn(Optional.empty());
        when(closes.closeOf(any())).thenReturn(Optional.empty());

        TokenRefreshResult result = service.refresh(session.getId(), "signed", "signature");

        assertThat(result.expiresAt()).isEqualTo(fixed.plus(Duration.ofMinutes(10)));
        assertThat(session.getTokenExpiresAt()).isEqualTo(fixed.plus(Duration.ofMinutes(10)));
    }

    @Test
    void anUnlimitedSessionRenewsAgainstTheTokenLifetimeAlone() {
        AssessmentSessionEntity session = session(null);
        stubRefresh(session);
        when(deadlines.deadlineOf(any())).thenReturn(Optional.empty());
        when(closes.closeOf(any())).thenReturn(Optional.empty());

        TokenRefreshResult result = service.refresh(session.getId(), "signed", "signature");

        assertThat(result.expiresAt()).isEqualTo(NOW.plus(Duration.ofMinutes(30)));
        assertThat(session.getTokenExpiresAt()).isEqualTo(NOW.plus(Duration.ofMinutes(30)));
    }

    @Test
    void aSessionEndedBySubmitCannotRenewItsTokenAndNothingIsIssued() {
        AssessmentSessionEntity session = session(null);
        session.end(SessionEndReason.SUBMIT, NOW.minusSeconds(30));
        when(sessions.lockById(session.getId())).thenReturn(Optional.of(session));

        assertThatThrownBy(() -> service.refresh(session.getId(), "signed", "signature"))
                .isInstanceOf(SessionTokenInvalidException.class);
        verify(accessTokens, never()).issue(any(), any(), any());
        verify(signedRequests, never()).verify(any(), any(), any(), any());
    }

    @Test
    void renewalDuringLateWindowIsCappedAtLateClosePlusGrace() {
        Instant lateClose = NOW.plus(Duration.ofMinutes(20));
        AssessmentSessionEntity session = session(lateClose);
        stubRefresh(session);
        when(attempts.findById("attempt-1")).thenReturn(Optional.of(AttemptEntity.builder().id("attempt-1")
                .studentId("student-1").deadline(NOW.minus(Duration.ofHours(1))).lateCloseAt(lateClose).build()));
        when(deadlines.deadlineOf(any())).thenReturn(Optional.of(NOW.minus(Duration.ofHours(1))));
        when(closes.closeOf(any())).thenReturn(Optional.empty());

        TokenRefreshResult result = service.refresh(session.getId(), "signed", "signature");

        assertThat(result.expiresAt()).isEqualTo(lateClose.plus(Duration.ofMinutes(10)));
    }
}
