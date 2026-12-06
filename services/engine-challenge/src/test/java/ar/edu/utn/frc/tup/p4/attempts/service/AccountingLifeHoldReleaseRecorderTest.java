package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLifeHoldReleaseEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLifeHoldReleaseRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** Unit tests for {@link AccountingLifeHoldReleaseRecorder}. */
@ExtendWith(MockitoExtension.class)
class AccountingLifeHoldReleaseRecorderTest {

    private static final Instant NOW = Instant.parse("2026-10-20T14:30:00Z");

    @Mock
    private AttemptLifeHoldReleaseRepository releases;

    @Mock
    private AttemptRepository attempts;

    private AccountingLifeHoldReleaseRecorder recorder;

    private final UUID eventId = UUID.randomUUID();
    private final UUID attemptId = UUID.randomUUID();
    private final String holdId = UUID.randomUUID().toString();
    private final Instant releasedAt = Instant.parse("2026-10-20T14:29:00Z");

    @BeforeEach
    void setUp() {
        recorder = new AccountingLifeHoldReleaseRecorder(
                releases, attempts, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void validatesRequiredFieldsAndBounds() {
        assertThatThrownBy(() -> recorder.record(
                null, attemptId, holdId, AccountingLifeHoldReleaseRecorder.TECHNICAL_RESERVATION_RELEASE, releasedAt))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Life hold release identities cannot be null");

        assertThatThrownBy(() -> recorder.record(
                eventId, null, holdId, AccountingLifeHoldReleaseRecorder.TECHNICAL_RESERVATION_RELEASE, releasedAt))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Life hold release identities cannot be null");

        assertThatThrownBy(() -> recorder.record(
                eventId, attemptId, holdId, AccountingLifeHoldReleaseRecorder.TECHNICAL_RESERVATION_RELEASE, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Life hold release identities cannot be null");

        assertThatThrownBy(() -> recorder.record(
                eventId, attemptId, "  ", AccountingLifeHoldReleaseRecorder.TECHNICAL_RESERVATION_RELEASE, releasedAt))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Life hold release identifier cannot be blank");

        assertThatThrownBy(() -> recorder.record(
                eventId, attemptId, null, AccountingLifeHoldReleaseRecorder.TECHNICAL_RESERVATION_RELEASE, releasedAt))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Life hold release identifier cannot be blank");

        assertThatThrownBy(() -> recorder.record(
                eventId, attemptId, "x".repeat(37),
                AccountingLifeHoldReleaseRecorder.TECHNICAL_RESERVATION_RELEASE, releasedAt))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Life hold release identifier exceeds 36 characters");

        assertThatThrownBy(() -> recorder.record(eventId, attemptId, holdId, " ", releasedAt))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Life hold release reason cannot be blank");

        assertThatThrownBy(() -> recorder.record(eventId, attemptId, holdId, null, releasedAt))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Life hold release reason cannot be blank");

        assertThatThrownBy(() -> recorder.record(eventId, attemptId, holdId, "r".repeat(65), releasedAt))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Life hold release reason exceeds 64 characters");
    }

    @Test
    void ignoresDuplicateEventId() {
        when(releases.existsById(eventId)).thenReturn(true);

        recorder.record(eventId, attemptId, holdId,
                AccountingLifeHoldReleaseRecorder.TECHNICAL_RESERVATION_RELEASE, releasedAt);

        verify(attempts, never()).findById(any());
        verify(releases, never()).save(any());
    }

    @Test
    void rejectsUnknownAttempt() {
        when(releases.existsById(eventId)).thenReturn(false);
        when(attempts.findById(attemptId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> recorder.record(eventId, attemptId, holdId,
                AccountingLifeHoldReleaseRecorder.TECHNICAL_RESERVATION_RELEASE, releasedAt))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Unknown attempt: " + attemptId);
    }

    @Test
    void clearsMatchingHoldOnTechnicalRelease() {
        AttemptEntity attempt = AttemptEntity.builder()
                .id(attemptId)
                .lifeHoldId(holdId)
                .build();
        when(releases.existsById(eventId)).thenReturn(false);
        when(attempts.findById(attemptId)).thenReturn(Optional.of(attempt));

        recorder.record(eventId, attemptId, holdId,
                AccountingLifeHoldReleaseRecorder.TECHNICAL_RESERVATION_RELEASE, releasedAt);

        assertThat(attempt.getLifeHoldId()).isNull();
        assertThat(attempt.getUpdatedAt()).isEqualTo(LocalDateTime.ofInstant(NOW, ZoneOffset.UTC));
        verify(attempts).save(attempt);

        ArgumentCaptor<AttemptLifeHoldReleaseEntity> captor =
                ArgumentCaptor.forClass(AttemptLifeHoldReleaseEntity.class);
        verify(releases).save(captor.capture());
        assertThat(captor.getValue().getEventId()).isEqualTo(eventId);
        assertThat(captor.getValue().getAttemptId()).isEqualTo(attemptId);
        assertThat(captor.getValue().getLifeHoldId()).isEqualTo(holdId);
        assertThat(captor.getValue().getReleaseReason())
                .isEqualTo(AccountingLifeHoldReleaseRecorder.TECHNICAL_RESERVATION_RELEASE);
        assertThat(captor.getValue().getReleasedAt()).isEqualTo(releasedAt);
        assertThat(captor.getValue().getReceivedAt()).isEqualTo(NOW);
    }

    @Test
    void leavesHoldUntouchedWhenReasonOrHoldIdDiffers() {
        String otherHoldId = UUID.randomUUID().toString();
        AttemptEntity attempt = AttemptEntity.builder()
                .id(attemptId)
                .lifeHoldId(otherHoldId)
                .build();
        when(releases.existsById(eventId)).thenReturn(false);
        when(attempts.findById(attemptId)).thenReturn(Optional.of(attempt));

        recorder.record(eventId, attemptId, holdId,
                AccountingLifeHoldReleaseRecorder.TECHNICAL_RESERVATION_RELEASE, releasedAt);

        assertThat(attempt.getLifeHoldId()).isEqualTo(otherHoldId);
        verify(attempts, never()).save(any());
        verify(releases).save(any());

        UUID secondEventId = UUID.randomUUID();
        when(releases.existsById(secondEventId)).thenReturn(false);
        recorder.record(secondEventId, attemptId, otherHoldId, "OTHER_REASON", releasedAt);

        assertThat(attempt.getLifeHoldId()).isEqualTo(otherHoldId);
        verify(attempts, never()).save(any());
    }
}
