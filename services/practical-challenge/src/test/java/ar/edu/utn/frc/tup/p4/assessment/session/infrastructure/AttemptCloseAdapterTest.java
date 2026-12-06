package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptClose;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptDeadlinePort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionEndReason;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentUnavailableException;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.support.MutableClock;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** CON-301: the real read side of the attempt close, without the deadline job of HU-25/HU-26. */
class AttemptCloseAdapterTest {

    private static final Instant NOW = Instant.parse("2026-10-03T12:00:00Z");
    private static final Instant SUBMITTED_AT = NOW.minus(Duration.ofMinutes(40));

    private final AttemptDeadlinePort deadlines = mock(AttemptDeadlinePort.class, org.mockito.Mockito.CALLS_REAL_METHODS);

    private final MutableClock clock = new MutableClock(NOW);

    private final AttemptCloseAdapter adapter = new AttemptCloseAdapter(deadlines, clock);

    private AttemptEntity attempt() {
        return AttemptEntity.builder().id("attempt").studentId("student")
                .creationDatetime(NOW.minus(Duration.ofHours(2))).build();
    }

    @Test
    void aSubmittedAttemptClosesBySubmitAtItsStoredInstantWithoutConsultingTheDeadline() {
        AttemptEntity attempt = AttemptEntity.builder().id("attempt").studentId("student")
                .creationDatetime(NOW.minus(Duration.ofHours(2))).submissionDatetime(SUBMITTED_AT).build();
        doThrow(new AssessmentUnavailableException("the attempt deadline (T03)")).when(deadlines).deadlineOf(any());

        assertThat(adapter.closeOf(attempt)).contains(new AttemptClose(SUBMITTED_AT, SessionEndReason.SUBMIT));
        verify(deadlines, never()).deadlineOf(any());
    }

    @Test
    void anAttemptWithoutASubmissionAndWithAFutureDeadlineIsOpen() {
        when(deadlines.deadlineOf(any())).thenReturn(Optional.of(NOW.plus(Duration.ofHours(1))));

        assertThat(adapter.closeOf(attempt())).isEmpty();
    }

    @Test
    void aPassedDeadlineClosesItAsExpiredAtTheDeadline() {
        when(deadlines.deadlineOf(any())).thenReturn(Optional.of(NOW.minusSeconds(30)));

        assertThat(adapter.closeOf(attempt())).contains(new AttemptClose(NOW.minusSeconds(30), SessionEndReason.EXPIRED));
    }

    @Test
    void theDeadlineInstantItselfAlreadyClosesIt() {
        when(deadlines.deadlineOf(any())).thenReturn(Optional.of(NOW));

        assertThat(adapter.closeOf(attempt())).contains(new AttemptClose(NOW, SessionEndReason.EXPIRED));
    }

    @Test
    void anAttemptWithoutADeadlineIsUnlimitedAndNeverClosesByExpiry() {
        when(deadlines.deadlineOf(any())).thenReturn(Optional.empty());

        assertThat(adapter.closeOf(attempt())).isEmpty();
    }

    @Test
    void anAttemptFrozenByTheDeadlineJobClosesAsExpiredAtTheDeadlineNotAsASubmit() {
        Instant deadline = NOW.minus(Duration.ofMinutes(5));
        AttemptEntity frozen = AttemptEntity.builder().id("attempt").studentId("student")
                .submissionDatetime(NOW.minus(Duration.ofMinutes(4)))
                .freezeMode(AttemptEntity.FREEZE_MODE_AUTO_DEADLINE).build();
        when(deadlines.deadlineOf(any())).thenReturn(Optional.of(deadline));

        assertThat(adapter.closeOf(frozen)).contains(new AttemptClose(deadline, SessionEndReason.EXPIRED));
    }

    @Test
    void aLaterDeadlineNeverMovesTheCloseOfAnAttemptTheJobAlreadyFroze() {
        Instant frozenAt = NOW.minus(Duration.ofMinutes(4));
        AttemptEntity frozen = AttemptEntity.builder().id("attempt").studentId("student")
                .submissionDatetime(frozenAt).freezeMode(AttemptEntity.FREEZE_MODE_AUTO_DEADLINE).build();
        when(deadlines.deadlineOf(any())).thenReturn(Optional.of(NOW.plus(Duration.ofHours(1))));

        assertThat(adapter.closeOf(frozen)).contains(new AttemptClose(frozenAt, SessionEndReason.EXPIRED));
    }

    @Test
    void aSubmitBeforeTheDeadlineKeepsTheSubmitPrecedence() {
        when(deadlines.deadlineOf(any())).thenReturn(Optional.of(NOW.plus(Duration.ofMinutes(10))));
        AttemptEntity submitted = AttemptEntity.builder().id("attempt").studentId("student")
                .submissionDatetime(SUBMITTED_AT).build();

        assertThat(adapter.closeOf(submitted)).contains(new AttemptClose(SUBMITTED_AT, SessionEndReason.SUBMIT));
        verify(deadlines, never()).deadlineOf(any());
    }

    @Test
    void itNeverWritesToTheAttempt() {
        when(deadlines.deadlineOf(any())).thenReturn(Optional.of(NOW.minusSeconds(30)));
        AttemptEntity attempt = attempt();

        adapter.closeOf(attempt);

        assertThat(attempt.getSubmissionDatetime()).isNull();
        assertThat(attempt.getSubmittedSha()).isNull();
    }

    @Test
    void lateWindowIsOpenBetweenDeadlineAndLateClose() {
        AttemptEntity attempt = AttemptEntity.builder().id("attempt").studentId("student")
                .creationDatetime(NOW.minus(Duration.ofHours(2))).deadline(NOW.minus(Duration.ofHours(1)))
                .lateCloseAt(NOW.plus(Duration.ofHours(1))).build();
        when(deadlines.deadlineOf(any())).thenReturn(Optional.of(NOW.minus(Duration.ofHours(1))));

        assertThat(adapter.closeOf(attempt)).isEmpty();
    }

    @Test
    void lateWindowClosesAtLateCloseAsExpired() {
        AttemptEntity attempt = AttemptEntity.builder().id("attempt").studentId("student")
                .creationDatetime(NOW.minus(Duration.ofHours(2))).deadline(NOW.minus(Duration.ofHours(1)))
                .lateCloseAt(NOW.minusSeconds(1)).build();
        when(deadlines.deadlineOf(any())).thenReturn(Optional.of(NOW.minus(Duration.ofHours(1))));

        assertThat(adapter.closeOf(attempt)).contains(new AttemptClose(NOW.minusSeconds(1), SessionEndReason.EXPIRED));
    }

    @Test
    void anAttemptFrozenAtItsLateCloseClosesAsExpiredAtTheLateClose() {
        Instant lateClose = NOW.minus(Duration.ofMinutes(5));
        AttemptEntity attempt = AttemptEntity.builder().id("attempt").studentId("student")
                .creationDatetime(NOW.minus(Duration.ofHours(2))).deadline(NOW.minus(Duration.ofHours(1)))
                .lateCloseAt(lateClose).submissionDatetime(lateClose)
                .freezeMode(AttemptEntity.FREEZE_MODE_AUTO_DEADLINE).build();
        when(deadlines.deadlineOf(any())).thenReturn(Optional.of(NOW.minus(Duration.ofHours(1))));

        assertThat(adapter.closeOf(attempt)).contains(new AttemptClose(lateClose, SessionEndReason.EXPIRED));
    }
}
