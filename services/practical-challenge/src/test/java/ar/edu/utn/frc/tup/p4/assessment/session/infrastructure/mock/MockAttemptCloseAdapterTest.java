package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptClose;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptDeadlinePort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionEndReason;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.support.MutableClock;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MockAttemptCloseAdapterTest {

    private static final Instant NOW = Instant.parse("2026-10-03T12:00:00Z");

    private final MutableClock clock = new MutableClock(NOW);

    private final AttemptDeadlinePort deadlines = mock(AttemptDeadlinePort.class, org.mockito.Mockito.CALLS_REAL_METHODS);

    private final MockAttemptCloseAdapter adapter = new MockAttemptCloseAdapter(deadlines, clock);

    private final AttemptEntity attempt = AttemptEntity.builder().id("attempt").studentId("student")
            .creationDatetime(NOW.minusSeconds(60)).build();

    private void deadlineAt(Instant deadline) {
        when(deadlines.deadlineOf(any())).thenReturn(Optional.of(deadline));
    }

    @Test
    void anOpenAttemptHasNoClose() {
        deadlineAt(NOW.plus(Duration.ofHours(1)));

        assertThat(adapter.closeOf(attempt)).isEmpty();
    }

    @Test
    void aSubmitRecordedByTheDevRouteClosesItFromNow() {
        deadlineAt(NOW.plus(Duration.ofHours(1)));

        adapter.recordSubmitNow("attempt");

        assertThat(adapter.closeOf(attempt)).contains(new AttemptClose(NOW, SessionEndReason.SUBMIT));
    }

    @Test
    void theRealSubmissionOfTheAttemptClosesItAtItsSubmissionTime() {
        deadlineAt(NOW.plus(Duration.ofHours(1)));
        attempt.recordSubmission("abc123");

        assertThat(adapter.closeOf(attempt))
                .contains(new AttemptClose(attempt.getSubmissionDatetime(), SessionEndReason.SUBMIT));
    }

    @Test
    void aPassedDeadlineClosesItAtTheDeadline() {
        deadlineAt(NOW.minusSeconds(30));

        assertThat(adapter.closeOf(attempt)).contains(new AttemptClose(NOW.minusSeconds(30), SessionEndReason.EXPIRED));
    }

    @Test
    void theDeadlineInstantItselfAlreadyClosesIt() {
        deadlineAt(NOW);

        assertThat(adapter.closeOf(attempt)).contains(new AttemptClose(NOW, SessionEndReason.EXPIRED));
    }

    @Test
    void theEarliestCloseWins() {
        deadlineAt(NOW.plus(Duration.ofMinutes(10)));
        adapter.recordSubmitNow("attempt");
        clock.advance(Duration.ofMinutes(20));

        assertThat(adapter.closeOf(attempt)).contains(new AttemptClose(NOW, SessionEndReason.SUBMIT));
    }

    @Test
    void itNeverWritesToTheAttempt() {
        deadlineAt(NOW.minusSeconds(30));
        adapter.recordSubmitNow("attempt");

        adapter.closeOf(attempt);

        assertThat(attempt.getSubmissionDatetime()).isNull();
        assertThat(attempt.getSubmittedSha()).isNull();
    }
}
