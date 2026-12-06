package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptDeadlinePort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionEndReason;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionLiveness;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionScope;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionState;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AttemptNotActiveException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SessionExpiredException;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionEntity;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AttemptCloseAdapter;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.SessionStore;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.support.MutableClock;
import ar.edu.utn.frc.tup.p4.support.SessionPropertiesFixture;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The flows that consume the close through the real {@link AttemptCloseAdapter}: the access
 * policy cuts Git and AI at once for a submitted attempt, the close service ends the session
 * after the grace, and an attempt without a deadline stays open for the read.
 */
class AttemptCloseFlowTest {

    private static final Instant NOW = Instant.parse("2026-10-03T12:00:00Z");
    private static final Instant SUBMITTED_AT = NOW.minusSeconds(60);

    private final AttemptJpaRepository attempts = mock(AttemptJpaRepository.class);
    private final AttemptDeadlinePort deadlines = mock(AttemptDeadlinePort.class, org.mockito.Mockito.CALLS_REAL_METHODS);
    private final MutableClock clock = new MutableClock(NOW);
    private final AttemptCloseAdapter closes = new AttemptCloseAdapter(deadlines, clock);
    private final SessionStore sessions = mock(SessionStore.class);
    private final SessionEvents events = mock(SessionEvents.class);
    private final AssessmentProperties properties = new AssessmentProperties(Duration.ofMinutes(5), "tpi-assessment",
            "env:X", 10, Duration.ofHours(1),
            new AssessmentProperties.Mock(false, Set.of(), Duration.ofHours(2)), SessionPropertiesFixture.defaults());

    private static AttemptEntity submittedAttempt() {
        return AttemptEntity.builder().id("attempt").studentId("student")
                .creationDatetime(NOW.minus(Duration.ofHours(2))).submissionDatetime(SUBMITTED_AT).build();
    }

    private static AssessmentSessionEntity activeSession() {
        return AssessmentSessionEntity.builder().id(UUID.randomUUID()).attemptId("attempt").studentId("student")
                .activeAttemptId("attempt").state(SessionState.ACTIVE).liveness(SessionLiveness.ONLINE)
                .tokenExpiresAt(NOW.plusSeconds(3600))
                .scopes(AssessmentSessionEntity.joinScopes(EnumSet.allOf(SessionScope.class))).build();
    }

    @Test
    void theAccessPolicyCutsGitAndAiAtOnceForASubmittedAttemptAndExpiresAfterTheGrace() {
        when(attempts.findById("attempt")).thenReturn(Optional.of(submittedAttempt()));
        SessionAccessPolicy policy = new SessionAccessPolicy(attempts, closes, properties,
                mock(DeadlineUploadClaimService.class));

        assertThatThrownBy(() -> policy.authorize(activeSession(), SessionScope.GIT, NOW))
                .isInstanceOf(AttemptNotActiveException.class);
        assertThatThrownBy(() -> policy.authorize(activeSession(), SessionScope.AI, NOW))
                .isInstanceOf(AttemptNotActiveException.class);
        assertThatCode(() -> policy.authorize(activeSession(), SessionScope.INGEST, NOW.plus(Duration.ofMinutes(8))))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> policy.authorize(activeSession(), SessionScope.INGEST, NOW.plus(Duration.ofMinutes(9))))
                .isInstanceOf(SessionExpiredException.class);
    }

    @Test
    void theCloseServiceEndsASubmittedSessionExactlyAfterTheGrace() {
        AssessmentSessionEntity session = activeSession();
        when(sessions.lockById(session.getId())).thenReturn(Optional.of(session));
        when(attempts.findById("attempt")).thenReturn(Optional.of(submittedAttempt()));
        SessionCloseService service = new SessionCloseService(sessions, attempts, closes, events, properties);

        assertThat(service.endIfDue(session.getId(), SUBMITTED_AT.plus(Duration.ofMinutes(10)).minusSeconds(1)))
                .isFalse();
        assertThat(service.endIfDue(session.getId(), SUBMITTED_AT.plus(Duration.ofMinutes(10)))).isTrue();

        assertThat(session.getState()).isEqualTo(SessionState.ENDED);
        assertThat(session.getEndReason()).isEqualTo(SessionEndReason.SUBMIT);
        assertThat(session.getEndedAt()).isEqualTo(SUBMITTED_AT);
        verify(sessions).update(session);
        verify(events).appendAfterCommit(session.getId(), "SESSION_ENDED", Map.of("reason", "SUBMIT"));
    }

    @Test
    void anAttemptWithoutADeadlineStaysOpenForTheAccessCheck() {
        AttemptEntity open = AttemptEntity.builder().id("attempt").studentId("student")
                .creationDatetime(NOW.minus(Duration.ofHours(2))).build();
        when(attempts.findById("attempt")).thenReturn(Optional.of(open));
        when(deadlines.deadlineOf(any())).thenReturn(Optional.empty());
        SessionAccessPolicy policy = new SessionAccessPolicy(attempts, closes, properties,
                mock(DeadlineUploadClaimService.class));

        assertThatCode(() -> policy.authorize(activeSession(), SessionScope.INGEST, NOW))
                .doesNotThrowAnyException();
    }
}
