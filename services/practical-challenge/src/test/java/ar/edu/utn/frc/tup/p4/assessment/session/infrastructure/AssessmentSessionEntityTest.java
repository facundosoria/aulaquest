package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionEndReason;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionLiveness;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionScope;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionState;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AssessmentSessionEntityTest {

    private static final Instant NOW = Instant.parse("2026-10-03T12:00:00Z");

    private static AssessmentSessionEntity active() {
        return AssessmentSessionEntity.builder().id(UUID.randomUUID()).attemptId("attempt").studentId("student")
                .activeAttemptId("attempt").state(SessionState.ACTIVE).liveness(SessionLiveness.ONLINE)
                .tokenExpiresAt(NOW.plusSeconds(600))
                .scopes(AssessmentSessionEntity.joinScopes(EnumSet.allOf(SessionScope.class))).build();
    }

    @Test
    void aNewSessionIsNewUntilPersisted() {
        AssessmentSessionEntity session = active();

        assertThat(session.isNew()).isTrue();
        session.markNotNew();
        assertThat(session.isNew()).isFalse();
    }

    @Test
    void anUnlimitedSessionHasNoFixedCapAndRenewsAgainstTheAttemptAlone() {
        AssessmentSessionEntity unlimited = active();
        Instant attemptDeadline = NOW.plusSeconds(300);

        assertThat(unlimited.capToTotalDeadline(attemptDeadline, Duration.ofMinutes(10)))
                .isEqualTo(attemptDeadline.plus(Duration.ofMinutes(10)));
        assertThat(unlimited.fixedDeadlineCapOr(attemptDeadline, Duration.ofMinutes(10)))
                .isEqualTo(attemptDeadline);
    }

    @Test
    void aFixedCapClampsRenewalsEvenWithoutAnAttemptDeadline() {
        Instant fixed = NOW.plusSeconds(900);
        AssessmentSessionEntity capped = AssessmentSessionEntity.builder()
                .id(UUID.randomUUID()).attemptId("attempt").studentId("student")
                .activeAttemptId("attempt").state(SessionState.ACTIVE).liveness(SessionLiveness.ONLINE)
                .tokenExpiresAt(NOW.plusSeconds(600)).totalDeadlineAt(fixed)
                .scopes(AssessmentSessionEntity.joinScopes(EnumSet.allOf(SessionScope.class))).build();

        assertThat(capped.fixedDeadlineCapOr(NOW.plusSeconds(3600), Duration.ofMinutes(10)))
                .isEqualTo(fixed.plus(Duration.ofMinutes(10)));
        assertThat(capped.capToTotalDeadline(NOW.plusSeconds(300), Duration.ofMinutes(10)))
                .isEqualTo(NOW.plusSeconds(300).plus(Duration.ofMinutes(10)));
    }

    @Test
    void aLegacyFarCapIsStillRefused() {
        AssessmentSessionEntity legacy = AssessmentSessionEntity.builder()
                .id(UUID.randomUUID()).attemptId("attempt").studentId("student")
                .activeAttemptId("attempt").state(SessionState.ACTIVE).liveness(SessionLiveness.ONLINE)
                .tokenExpiresAt(NOW.plusSeconds(600)).totalDeadlineAt(Instant.parse("9999-12-31T23:59:59Z"))
                .scopes(AssessmentSessionEntity.joinScopes(EnumSet.allOf(SessionScope.class))).build();

        assertThatThrownBy(() -> legacy.fixedDeadlineCapOr(NOW, Duration.ofMinutes(10)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void joinsAndSplitsTheScopes() {
        AssessmentSessionEntity session = active();

        assertThat(session.getScopes()).isEqualTo("AI,GIT,INGEST,SUBMIT");
        assertThat(session.scopeSet()).containsExactlyInAnyOrder(SessionScope.values());
    }

    @Test
    void revokingClosesTheSessionAndFreesTheAttempt() {
        AssessmentSessionEntity session = active();

        session.revoke(SessionEndReason.LOGOUT, "student", NOW);

        assertThat(session.getState()).isEqualTo(SessionState.REVOKED);
        assertThat(session.getEndReason()).isEqualTo(SessionEndReason.LOGOUT);
        assertThat(session.getEndedBy()).isEqualTo("student");
        assertThat(session.getEndedAt()).isEqualTo(NOW);
        assertThat(session.getActiveAttemptId()).isNull();
        assertThat(session.isActive()).isFalse();
    }

    @Test
    void endingAndExpiringCloseTheSession() {
        AssessmentSessionEntity ended = active();
        ended.end(SessionEndReason.SUBMIT, NOW);
        AssessmentSessionEntity expired = active();
        expired.expire(NOW);

        assertThat(ended.getState()).isEqualTo(SessionState.ENDED);
        assertThat(ended.getEndReason()).isEqualTo(SessionEndReason.SUBMIT);
        assertThat(expired.getState()).isEqualTo(SessionState.EXPIRED);
        assertThat(expired.getActiveAttemptId()).isNull();
    }

    @Test
    void aTerminalStateNeverChanges() {
        AssessmentSessionEntity session = active();
        session.revoke(SessionEndReason.ADMIN, "admin", NOW);

        assertThatThrownBy(() -> session.end(SessionEndReason.SUBMIT, NOW)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> session.expire(NOW)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> session.revoke(SessionEndReason.LOGOUT, null, NOW))
                .isInstanceOf(IllegalStateException.class);
        assertThat(session.getState()).isEqualTo(SessionState.REVOKED);
    }

    @Test
    void aSubmitOrADeadlineNeverRevokeAndALogoutNeverEnds() {
        AssessmentSessionEntity session = active();

        assertThatThrownBy(() -> session.revoke(SessionEndReason.SUBMIT, null, NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> session.revoke(SessionEndReason.EXPIRED, null, NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> session.end(SessionEndReason.LOGOUT, NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(session.isActive()).isTrue();
    }

    @Test
    void theEndReasonsSplitBetweenRevokingAndEnding() {
        assertThat(SessionEndReason.LOGOUT.revokes()).isTrue();
        assertThat(SessionEndReason.ADMIN.revokes()).isTrue();
        assertThat(SessionEndReason.SUPERSEDED.revokes()).isTrue();
        assertThat(SessionEndReason.SUBMIT.revokes()).isFalse();
        assertThat(SessionEndReason.EXPIRED.revokes()).isFalse();
        assertThat(SessionState.ACTIVE.isTerminal()).isFalse();
        assertThat(SessionState.ENDED.isTerminal()).isTrue();
    }

    @Test
    void supersedingRevokesTheSessionAndLinksTheNewOne() {
        AssessmentSessionEntity session = active();
        UUID replacement = UUID.randomUUID();

        session.supersede(replacement, NOW);

        assertThat(session.getState()).isEqualTo(SessionState.REVOKED);
        assertThat(session.getEndReason()).isEqualTo(SessionEndReason.SUPERSEDED);
        assertThat(session.getSupersededBySessionId()).isEqualTo(replacement);
        assertThat(session.getActiveAttemptId()).isNull();
        assertThat(session.getEndedBy()).isNull();
        assertThatThrownBy(() -> session.supersede(UUID.randomUUID(), NOW)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void revokingKeepsTheNoteOfTheActor() {
        AssessmentSessionEntity session = active();

        session.revoke(SessionEndReason.ADMIN, "admin-1", "Reported lost laptop", NOW);

        assertThat(session.getEndedBy()).isEqualTo("admin-1");
        assertThat(session.getEndNote()).isEqualTo("Reported lost laptop");
    }

    @Test
    void theReadySignalKeepsItsFirstMomentAndOnlyAnActiveSessionTakesIt() {
        AssessmentSessionEntity session = active();
        assertThat(session.getDesktopReadyAt()).isNull();

        assertThat(session.recordDesktopReady(NOW)).isTrue();
        assertThat(session.recordDesktopReady(NOW.plusSeconds(30))).isFalse();
        assertThat(session.getDesktopReadyAt()).isEqualTo(NOW);

        AssessmentSessionEntity ended = active();
        ended.end(SessionEndReason.SUBMIT, NOW);
        assertThat(ended.recordDesktopReady(NOW)).isFalse();
        assertThat(ended.getDesktopReadyAt()).isNull();
    }

    @Test
    void aSignalKeepsTheSessionOnlineAndNeverMovesLastSignalBack() {
        AssessmentSessionEntity session = active();

        assertThat(session.recordSignal(NOW)).isFalse();
        assertThat(session.getLastSignalAt()).isEqualTo(NOW);
        session.recordSignal(NOW.minusSeconds(5));
        assertThat(session.getLastSignalAt()).isEqualTo(NOW);
    }

    @Test
    void aSilentSessionGoesOfflineAtTheThresholdAndASignalBringsItBack() {
        AssessmentSessionEntity session = active();
        session.recordSignal(NOW);

        assertThat(session.goOfflineIfSilent(NOW.minusMillis(1))).isFalse();
        assertThat(session.goOfflineIfSilent(NOW)).isTrue();
        assertThat(session.getLiveness()).isEqualTo(SessionLiveness.OFFLINE);
        assertThat(session.goOfflineIfSilent(NOW.plusSeconds(60))).isFalse();
        assertThat(session.recordSignal(NOW.plusSeconds(90))).isTrue();
        assertThat(session.getLiveness()).isEqualTo(SessionLiveness.ONLINE);
    }

    @Test
    void aClosedSessionIgnoresSignalsAndNeverGoesOffline() {
        AssessmentSessionEntity session = active();
        session.revoke(SessionEndReason.LOGOUT, "student", NOW);

        assertThat(session.recordSignal(NOW.plusSeconds(1))).isFalse();
        assertThat(session.goOfflineIfSilent(NOW.plusSeconds(600))).isFalse();
        assertThat(session.getLiveness()).isEqualTo(SessionLiveness.ONLINE);
    }
}
