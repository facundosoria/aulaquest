package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.configs.GoalProperties;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.repositories.GoalRepository;
import ar.edu.utn.frc.tup.p4.services.GoalNotificationPublisher;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("GoalClosingSoonServiceImpl unit tests")
class GoalClosingSoonServiceImplTest {

    private static final Instant NOW_INSTANT = Instant.parse("2026-10-17T12:00:00Z");
    private static final ZoneId UTC = ZoneId.of("UTC");
    private static final Clock FIXED_CLOCK = Clock.fixed(NOW_INSTANT, UTC);
    private static final LocalDateTime NOW = LocalDateTime.now(FIXED_CLOCK);

    @Mock
    private GoalRepository goalRepository;

    @Mock
    private GoalNotificationPublisher goalNotificationPublisher;

    @Mock
    private PlatformTransactionManager transactionManager;

    private GoalProperties goalProperties;
    private GoalClosingSoonServiceImpl closingSoonService;

    @BeforeEach
    void setUp() {
        lenient().when(transactionManager.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(mock(TransactionStatus.class));
        TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);

        goalProperties = new GoalProperties();
        goalProperties.setClosingSoonWindow(Duration.ofHours(24));

        closingSoonService = new GoalClosingSoonServiceImpl(
                goalRepository,
                goalNotificationPublisher,
                goalProperties,
                transactionTemplate,
                FIXED_CLOCK
        );
    }

    private GoalEntity createGoal(Long id, GoalStatus status, LocalDateTime closesAt, LocalDateTime notifiedAt, boolean deleted) {
        return GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(id)
                .status(status)
                .closesAt(closesAt)
                .closingSoonNotifiedAt(notifiedAt)
                .deleted(deleted)
                .build();
    }

    @Test
    @DisplayName("notifyClosingSoon: eligible candidate records notified timestamp, saves and publishes intent")
    void notifyClosingSoon_eligibleCandidate_shouldRecordAndPublish() {
        LocalDateTime closesAt = NOW.plusHours(12);
        GoalEntity goal = createGoal(100L, GoalStatus.OPEN, closesAt, null, false);

        when(goalRepository.findCandidateClosingSoonGoalIds(NOW, NOW.plusHours(24)))
                .thenReturn(List.of(100L));
        when(goalRepository.findByIdForUpdate(100L))
                .thenReturn(Optional.of(goal));

        closingSoonService.notifyClosingSoon();

        assertThat(goal.getClosingSoonNotifiedAt()).isEqualTo(NOW);
        verify(goalRepository).save(goal);
        verify(goalNotificationPublisher).goalClosingSoon(goal);
    }

    @Test
    @DisplayName("notifyClosingSoon: candidate no longer found by id under lock is safely skipped")
    void notifyClosingSoon_candidateNotFound_shouldSkip() {
        when(goalRepository.findCandidateClosingSoonGoalIds(NOW, NOW.plusHours(24)))
                .thenReturn(List.of(100L));
        when(goalRepository.findByIdForUpdate(100L))
                .thenReturn(Optional.empty());

        closingSoonService.notifyClosingSoon();

        verify(goalRepository, never()).save(any());
        verify(goalNotificationPublisher, never()).goalClosingSoon(any());
    }

    @Test
    @DisplayName("notifyClosingSoon: candidate whose status changed from OPEN is not notified")
    void notifyClosingSoon_statusNotOpen_shouldSkip() {
        GoalEntity goal = createGoal(100L, GoalStatus.SETTLING, NOW.plusHours(12), null, false);

        when(goalRepository.findCandidateClosingSoonGoalIds(NOW, NOW.plusHours(24)))
                .thenReturn(List.of(100L));
        when(goalRepository.findByIdForUpdate(100L))
                .thenReturn(Optional.of(goal));

        closingSoonService.notifyClosingSoon();

        verify(goalRepository, never()).save(any());
        verify(goalNotificationPublisher, never()).goalClosingSoon(any());
    }

    @Test
    @DisplayName("notifyClosingSoon: candidate whose status is CANCELLED is not notified")
    void notifyClosingSoon_statusCancelled_shouldSkip() {
        GoalEntity goal = createGoal(100L, GoalStatus.CANCELLED, NOW.plusHours(12), null, false);

        when(goalRepository.findCandidateClosingSoonGoalIds(NOW, NOW.plusHours(24)))
                .thenReturn(List.of(100L));
        when(goalRepository.findByIdForUpdate(100L))
                .thenReturn(Optional.of(goal));

        closingSoonService.notifyClosingSoon();

        verify(goalRepository, never()).save(any());
        verify(goalNotificationPublisher, never()).goalClosingSoon(any());
    }

    @Test
    @DisplayName("notifyClosingSoon: deleted candidate is not notified")
    void notifyClosingSoon_deletedCandidate_shouldSkip() {
        GoalEntity goal = createGoal(100L, GoalStatus.OPEN, NOW.plusHours(12), null, true);

        when(goalRepository.findCandidateClosingSoonGoalIds(NOW, NOW.plusHours(24)))
                .thenReturn(List.of(100L));
        when(goalRepository.findByIdForUpdate(100L))
                .thenReturn(Optional.of(goal));

        closingSoonService.notifyClosingSoon();

        verify(goalRepository, never()).save(any());
        verify(goalNotificationPublisher, never()).goalClosingSoon(any());
    }

    @Test
    @DisplayName("notifyClosingSoon: candidate already notified (e.g. by concurrent instance) is not notified again")
    void notifyClosingSoon_alreadyNotified_shouldSkip() {
        GoalEntity goal = createGoal(100L, GoalStatus.OPEN, NOW.plusHours(12), NOW.minusHours(1), false);

        when(goalRepository.findCandidateClosingSoonGoalIds(NOW, NOW.plusHours(24)))
                .thenReturn(List.of(100L));
        when(goalRepository.findByIdForUpdate(100L))
                .thenReturn(Optional.of(goal));

        closingSoonService.notifyClosingSoon();

        verify(goalRepository, never()).save(any());
        verify(goalNotificationPublisher, never()).goalClosingSoon(any());
    }

    @Test
    @DisplayName("notifyClosingSoon: candidate whose deadline is <= now is not notified")
    void notifyClosingSoon_deadlineExpired_shouldSkip() {
        GoalEntity goal = createGoal(100L, GoalStatus.OPEN, NOW, null, false);

        when(goalRepository.findCandidateClosingSoonGoalIds(NOW, NOW.plusHours(24)))
                .thenReturn(List.of(100L));
        when(goalRepository.findByIdForUpdate(100L))
                .thenReturn(Optional.of(goal));

        closingSoonService.notifyClosingSoon();

        verify(goalRepository, never()).save(any());
        verify(goalNotificationPublisher, never()).goalClosingSoon(any());
    }

    @Test
    @DisplayName("notifyClosingSoon: candidate whose deadline is beyond window is not notified")
    void notifyClosingSoon_deadlineBeyondWindow_shouldSkip() {
        GoalEntity goal = createGoal(100L, GoalStatus.OPEN, NOW.plusHours(25), null, false);

        when(goalRepository.findCandidateClosingSoonGoalIds(NOW, NOW.plusHours(24)))
                .thenReturn(List.of(100L));
        when(goalRepository.findByIdForUpdate(100L))
                .thenReturn(Optional.of(goal));

        closingSoonService.notifyClosingSoon();

        verify(goalRepository, never()).save(any());
        verify(goalNotificationPublisher, never()).goalClosingSoon(any());
    }

    @Test
    @DisplayName("notifyClosingSoon: failure on one candidate does not interrupt subsequent candidates")
    void notifyClosingSoon_exceptionOnOneGoal_shouldContinueWithOthers() {
        GoalEntity failingGoal = createGoal(100L, GoalStatus.OPEN, NOW.plusHours(12), null, false);
        GoalEntity successfulGoal = createGoal(200L, GoalStatus.OPEN, NOW.plusHours(6), null, false);

        when(goalRepository.findCandidateClosingSoonGoalIds(NOW, NOW.plusHours(24)))
                .thenReturn(List.of(100L, 200L));
        when(goalRepository.findByIdForUpdate(100L))
                .thenThrow(new RuntimeException("Simulated database timeout"));
        when(goalRepository.findByIdForUpdate(200L))
                .thenReturn(Optional.of(successfulGoal));

        closingSoonService.notifyClosingSoon();

        verify(goalRepository).save(successfulGoal);
        verify(goalNotificationPublisher).goalClosingSoon(successfulGoal);
    }

    @Test
    @DisplayName("notifyClosingSoon: clocks in UTC and America/Argentina/Buenos_Aires "
            + "evaluate identical UTC bounds and persist UTC timestamp")
    void notifyClosingSoon_utcAndBuenosAiresClocks_shouldEvaluateIdenticalUtcBoundsAndTimestamp() {
        // Instant: 2026-10-17T12:00:00Z, deadline: 2026-10-18T11:00:00 UTC (23h)
        Instant instant = Instant.parse("2026-10-17T12:00:00Z");
        LocalDateTime expectedNowUtc = LocalDateTime.of(2026, 10, 17, 12, 0, 0);
        LocalDateTime expectedThresholdUtc = LocalDateTime.of(2026, 10, 18, 12, 0, 0);
        LocalDateTime closesAtUtc = LocalDateTime.of(2026, 10, 18, 11, 0, 0);

        Clock utcClock = Clock.fixed(instant, ZoneId.of("UTC"));
        Clock buenosAiresClock = Clock.fixed(instant, ZoneId.of("America/Argentina/Buenos_Aires"));

        TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);

        for (Clock testClock : List.of(utcClock, buenosAiresClock)) {
            GoalClosingSoonServiceImpl service = new GoalClosingSoonServiceImpl(
                    goalRepository,
                    goalNotificationPublisher,
                    goalProperties,
                    transactionTemplate,
                    testClock
            );

            GoalEntity goal = createGoal(500L, GoalStatus.OPEN, closesAtUtc, null, false);

            when(goalRepository.findCandidateClosingSoonGoalIds(expectedNowUtc, expectedThresholdUtc))
                    .thenReturn(List.of(500L));
            when(goalRepository.findByIdForUpdate(500L))
                    .thenReturn(Optional.of(goal));

            service.notifyClosingSoon();

            assertThat(goal.getClosingSoonNotifiedAt()).isEqualTo(expectedNowUtc);
            verify(goalRepository).save(goal);
            verify(goalNotificationPublisher).goalClosingSoon(goal);

            clearInvocations(goalRepository, goalNotificationPublisher);
        }
    }
}
