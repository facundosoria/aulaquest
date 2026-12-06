package ar.edu.utn.frc.tup.p4.attempts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptExpirationScheduler;
import ar.edu.utn.frc.tup.p4.outbox.AttemptClosureOutbox;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.TimeLimitAction;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import java.time.LocalDateTime;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class AttemptExpirationSchedulerTest {
    private static final LocalDateTime STARTED = LocalDateTime.of(2026, 10, 6, 10, 0);

    private final AttemptClosureOutbox closures = mock(AttemptClosureOutbox.class);
    private final AttemptExpirationScheduler scheduler = new AttemptExpirationScheduler(closures, 30);

    @Test
    void versionWithoutTimerOrDueDateSchedulesNothing() {
        AttemptEntity attempt = started();
        ChallengeVersionEntity version = new ChallengeVersionEntity();
        version.setTimeLimitMinutes(null);

        scheduler.scheduleExpiration(attempt, ChallengeType.THEORETICAL, version);

        assertThat(attempt.getExpiresAt()).isNull();
        verify(closures, never()).scheduleAttemptExpiration(any(), any(), any(), any());
    }

    @Test
    void limitedVersionSnapshotsExpiresAtAndSchedulesAlarmAfterGrace() {
        AttemptEntity attempt = started();
        ChallengeVersionEntity version = new ChallengeVersionEntity();
        version.setTimeLimitMinutes(25);

        scheduler.scheduleExpiration(attempt, ChallengeType.PRACTICAL, version);

        LocalDateTime expiresAt = STARTED.plusMinutes(25);
        assertThat(attempt.getExpiresAt()).isEqualTo(expiresAt);
        ArgumentCaptor<LocalDateTime> publishAt = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(closures).scheduleAttemptExpiration(
                eq(attempt), eq(ChallengeType.PRACTICAL), publishAt.capture(), eq(TimeLimitAction.MARK_LATE));
        assertThat(publishAt.getValue()).isEqualTo(expiresAt.plusSeconds(30));
    }

    @Test
    void dueDateAloneFreezesExpiresAtAndSchedulesAlarmAfterGrace() {
        AttemptEntity attempt = started();
        ChallengeVersionEntity version = new ChallengeVersionEntity();
        version.setTimeLimitMinutes(null);
        version.setDueDate(STARTED.plusMinutes(2));

        scheduler.scheduleExpiration(attempt, ChallengeType.THEORETICAL, version);

        assertThat(attempt.getExpiresAt()).isEqualTo(STARTED.plusMinutes(2));
        ArgumentCaptor<LocalDateTime> publishAt = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(closures).scheduleAttemptExpiration(
                eq(attempt), eq(ChallengeType.THEORETICAL), publishAt.capture(), eq(TimeLimitAction.SUBMIT));
        assertThat(publishAt.getValue()).isEqualTo(STARTED.plusMinutes(2).plusSeconds(30));
    }

    @Test
    void earlierVersionEndDateCapsTheAlarm() {
        AttemptEntity attempt = started();
        ChallengeVersionEntity version = new ChallengeVersionEntity();
        version.setTimeLimitMinutes(60);
        version.setDueDate(STARTED.plusMinutes(10));

        scheduler.scheduleExpiration(attempt, ChallengeType.THEORETICAL, version);

        assertThat(attempt.getExpiresAt()).isEqualTo(STARTED.plusMinutes(10));
        ArgumentCaptor<LocalDateTime> publishAt = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(closures).scheduleAttemptExpiration(
                eq(attempt), eq(ChallengeType.THEORETICAL), publishAt.capture(), eq(TimeLimitAction.SUBMIT));
        assertThat(publishAt.getValue()).isEqualTo(STARTED.plusMinutes(10).plusSeconds(30));
    }

    @Test
    void theoreticalScheduleReusesTheFrozenDeadlineInsteadOfReapplyingTheDueDate() {
        LocalDateTime frozenDeadline = STARTED.plusMinutes(10);
        AttemptEntity attempt = started();
        attempt.setExpiresAt(frozenDeadline);
        ChallengeVersionEntity version = new ChallengeVersionEntity();
        version.setTimeLimitMinutes(60);
        version.setDueDate(STARTED.plusMinutes(5));

        scheduler.scheduleExpiration(attempt, ChallengeType.THEORETICAL, version);

        assertThat(attempt.getExpiresAt()).isEqualTo(frozenDeadline);
        ArgumentCaptor<LocalDateTime> publishAt = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(closures).scheduleAttemptExpiration(
                eq(attempt), eq(ChallengeType.THEORETICAL), publishAt.capture(), eq(TimeLimitAction.SUBMIT));
        assertThat(publishAt.getValue()).isEqualTo(frozenDeadline.plusSeconds(30));
    }

    @Test
    void preservesExistingExpiresAtWhenAlreadySet() {
        LocalDateTime originalExpires = STARTED.plusMinutes(20);
        AttemptEntity attempt = started();
        attempt.setExpiresAt(originalExpires);

        ChallengeVersionEntity version = new ChallengeVersionEntity();
        version.setTimeLimitMinutes(60);

        scheduler.scheduleExpiration(attempt, ChallengeType.PRACTICAL, version);

        assertThat(attempt.getExpiresAt()).isEqualTo(originalExpires);
        ArgumentCaptor<LocalDateTime> publishAt = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(closures).scheduleAttemptExpiration(
                eq(attempt), eq(ChallengeType.PRACTICAL), publishAt.capture(), eq(TimeLimitAction.MARK_LATE));
        assertThat(publishAt.getValue()).isEqualTo(originalExpires.plusSeconds(30));
    }

    private static AttemptEntity started() {
        return AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .studentId(UUID.randomUUID())
                .challengeId(UUID.randomUUID())
                .status(AttemptStatus.STARTED)
                .startedAt(STARTED)
                .build();
    }

    @Test
    void frozenStudentClosesReplaceTheVersionDueDateForThatAttempt() {
        AttemptEntity attempt = started();
        attempt.setEffectiveClosesAt(STARTED.plusMinutes(5));
        ChallengeVersionEntity version = new ChallengeVersionEntity();
        version.setTimeLimitMinutes(null);
        version.setDueDate(STARTED.plusMinutes(2));

        scheduler.scheduleExpiration(attempt, ChallengeType.THEORETICAL, version);

        assertThat(attempt.getExpiresAt()).as("the version due date does not cap a student exception")
                .isEqualTo(STARTED.plusMinutes(5));
    }
}
