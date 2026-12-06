package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DeadlineFreezeProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.OverdueAttemptRepository;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.PendingDispatchRepository;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.PendingDispatchRepository.PendingDispatch;
import ar.edu.utn.frc.tup.p4.dtos.AttemptExecutionResponse;
import ar.edu.utn.frc.tup.p4.events.kafka.AttemptFinalizedPayload;
import ar.edu.utn.frc.tup.p4.events.kafka.EventPublisher;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeTypeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LanguageJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.services.AttemptExecutionService;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;
import ar.edu.utn.frc.tup.p4.support.MutableClock;
import ar.edu.utn.frc.tup.p4.workspace.application.AttemptBranchHeadResolver;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.stubbing.Answer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * SES-015 and GIT-014 on H2: the durable Sandbox dispatch intent that the deadline freeze commits
 * and the sweep retries until the evaluation is acknowledged. The real freeze, dispatcher,
 * repositories and sweeper run; only the provider, the workspace tree, the engine and the event bus
 * are mocked.
 */
@SpringBootTest(properties = {
        "app.assessment.enabled=true",
        "app.assessment.mock.enabled=true",
        "app.assessment.pairing-pepper-ref=inline:test-pepper",
        "app.assessment.deadline-freeze.batch-size=2"})
class DeadlineDispatchRetryIntegrationTest {

    private static final Instant START = Instant.parse("2026-10-09T12:00:00Z");
    private static final String SHA = "a".repeat(40);

    @Autowired
    private DeadlineFreezeSweeper sweeper;

    @Autowired
    private DeadlineFreezeService freezeService;

    @Autowired
    private PendingDispatchRetrier retrier;

    @Autowired
    private OverdueAttemptRepository overdue;

    @Autowired
    private PendingDispatchRepository pending;

    @Autowired
    private DeadlineSweepLock lock;

    @Autowired
    private DeadlineFreezeProperties properties;

    @Autowired
    private SessionMetrics metrics;

    @Autowired
    private MutableClock clock;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private AttemptJpaRepository attempts;

    @Autowired
    private LanguageJpaRepository languages;

    @Autowired
    private ProfileJpaRepository profiles;

    @Autowired
    private ChallengeTypeJpaRepository challengeTypes;

    @Autowired
    private PracticalChallengeJpaRepository challenges;

    @MockitoBean
    private AttemptBranchHeadResolver heads;

    @MockitoBean
    private WorkspaceService workspace;

    @MockitoBean
    private AttemptExecutionService execution;

    @MockitoBean
    private EngineCorrectionJpaRepository corrections;

    @MockitoBean
    private AttemptFrozenEvents frozenEvents;

    @MockitoBean
    private EventPublisher publisher;

    @TestConfiguration
    static class FixedClockConfig {

        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock(START);
        }
    }

    private AttemptFixture fixture;

    /** The attempts whose evaluation the engine stored an acknowledged correction for. */
    private final Set<String> acknowledged = ConcurrentHashMap.newKeySet();

    private Answer<AttemptExecutionResponse> acknowledging() {
        return invocation -> {
            // Stubbing another attempt calls this answer with matcher placeholders: ignore them.
            if (invocation.getArgument(0) != null) {
                acknowledged.add(invocation.getArgument(0));
            }
            return null;
        };
    }

    @BeforeEach
    void setUp() {
        acknowledged.clear();
        clock.set(START);
        fixture = new AttemptFixture(languages, profiles, challengeTypes, challenges, attempts);
        jdbc.update("UPDATE attempts SET deadline = NULL, late_close_at = NULL, dispatch_pending = false");
        reset(workspace, execution, heads, corrections);
        when(corrections.existsAcknowledgedEvaluation(any()))
                .thenAnswer(invocation -> acknowledged.contains(invocation.<String>getArgument(0)));
        when(execution.execute(any(), any(), any())).thenAnswer(acknowledging());
        clearInvocations(publisher, frozenEvents);
        when(workspace.getFilesForAttempt(any(), any())).thenReturn(List.of());
    }

    private String overdueAttempt() {
        String id = fixture.createAttempt("student-" + System.nanoTime()).getId();
        jdbc.update("UPDATE attempts SET deadline = ? WHERE attempt_id = ?",
                Timestamp.from(START.minus(Duration.ofMinutes(3))), id);
        when(heads.resolveHead(id)).thenReturn(Optional.of(SHA));
        return id;
    }

    private boolean pendingFlag(String id) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT dispatch_pending FROM attempts WHERE attempt_id = ?", Boolean.class, id));
    }

    @Test
    void aDeliveryFreezeCommitsTheIntentAndTheAcknowledgedDispatchClearsIt() {
        String id = overdueAttempt();

        sweeper.sweepDeadlines();

        verify(execution).execute(eq(id), any(), eq(START.minus(Duration.ofMinutes(3))));
        assertThat(pendingFlag(id)).isFalse();
    }

    @Test
    void aTreeFetchFailureLeavesTheIntentAndTheNextSweepRetriesAndClearsIt() {
        String id = overdueAttempt();
        when(workspace.getFilesForAttempt(id, SHA)).thenThrow(new ProviderTransientException("down"))
                .thenReturn(List.of());

        sweeper.sweepDeadlines();
        assertThat(pendingFlag(id)).isTrue();
        verify(execution, never()).execute(any(), any(), any());

        sweeper.sweepDeadlines();

        assertThat(pendingFlag(id)).isFalse();
        verify(execution, times(1)).execute(eq(id), any(), eq(START.minus(Duration.ofMinutes(3))));
    }

    @Test
    void aFailureBeforeTheCorrectionExistsKeepsTheIntentUntilTheEngineAcknowledges() {
        String id = overdueAttempt();
        when(execution.execute(eq(id), any(), any())).thenThrow(new IllegalStateException("engine down"))
                .thenThrow(new IllegalStateException("engine still down")).thenAnswer(acknowledging());

        sweeper.sweepDeadlines();
        sweeper.sweepDeadlines();
        assertThat(pendingFlag(id)).isTrue();

        sweeper.sweepDeadlines();

        assertThat(pendingFlag(id)).isFalse();
        verify(execution, times(3)).execute(eq(id), any(), eq(START.minus(Duration.ofMinutes(3))));
    }

    @Test
    void aNewSweeperInstanceAfterARestartRecoversTheDispatchTheOldOneLeftPending() {
        String id = overdueAttempt();
        when(execution.execute(eq(id), any(), any())).thenThrow(new IllegalStateException("process died"))
                .thenAnswer(acknowledging());
        sweeper.sweepDeadlines();
        assertThat(pendingFlag(id)).isTrue();

        DeadlineFreezeSweeper restarted = new DeadlineFreezeSweeper(freezeService, overdue, retrier,
                lock, properties, clock, metrics);
        restarted.sweepDeadlines();

        assertThat(pendingFlag(id)).isFalse();
    }

    @Test
    void theRetryNeverFreezesAgainNorRepublishesTheEvents() {
        String id = overdueAttempt();
        when(execution.execute(eq(id), any(), any())).thenThrow(new IllegalStateException("down"))
                .thenAnswer(acknowledging());
        sweeper.sweepDeadlines();
        Object frozenAt = jdbc.queryForObject("SELECT submission_datetime FROM attempts WHERE attempt_id = ?",
                Object.class, id);
        clock.set(START.plusSeconds(600));

        sweeper.sweepDeadlines();

        assertThat(jdbc.queryForObject("SELECT submission_datetime FROM attempts WHERE attempt_id = ?",
                Object.class, id)).isEqualTo(frozenAt);
        verify(publisher, times(1)).publishAttemptFinalized(new AttemptFinalizedPayload(id, START.minus(Duration.ofMinutes(3))));
        verify(frozenEvents, times(1)).appendDeadlineFreeze(id, SHA);
        verify(execution, times(2)).execute(eq(id), any(), eq(START.minus(Duration.ofMinutes(3))));
    }

    @Test
    void anAttemptFrozenWithoutADeliveryHasNoIntent() {
        String id = overdueAttempt();
        when(heads.resolveHead(id)).thenReturn(Optional.empty());

        sweeper.sweepDeadlines();

        assertThat(pendingFlag(id)).isFalse();
        verify(execution, never()).execute(any(), any(), any());
    }

    @Test
    void aFailingRetryNeverBlocksTheOtherPendingAttempts() {
        String broken = overdueAttempt();
        String healthy = overdueAttempt();
        when(execution.execute(eq(broken), any(), any())).thenThrow(new IllegalStateException("boom"));
        sweeper.sweepDeadlines();
        assertThat(pendingFlag(broken)).isTrue();
        assertThat(pendingFlag(healthy)).isFalse();
        jdbc.update("UPDATE attempts SET dispatch_pending = true WHERE attempt_id = ?", healthy);

        sweeper.sweepDeadlines();

        assertThat(pendingFlag(healthy)).isFalse();
        assertThat(pendingFlag(broken)).isTrue();
    }

    @Test
    void aNotConfiguredWorkspaceKeepsTheIntentAndTheAttemptIsRecoveredOnceItIsConfigured() {
        String id = overdueAttempt();
        when(workspace.getFilesForAttempt(id, SHA))
                .thenThrow(new WorkspaceNotConfiguredException("The Git workspace of the cohort is not configured"))
                .thenReturn(List.of());

        sweeper.sweepDeadlines();

        // No correction was stored, so the flag is the only thing that can bring the attempt back.
        assertThat(pendingFlag(id)).isTrue();
        verify(execution, never()).execute(any(), any(), any());

        sweeper.sweepDeadlines();

        assertThat(pendingFlag(id)).isFalse();
        verify(execution, times(1)).execute(eq(id), any(), eq(START.minus(Duration.ofMinutes(3))));
    }

    @Test
    void thePendingQueryLeavesOutAnIntentOlderThanTheRetryWindow() {
        String fresh = overdueAttempt();
        String stale = overdueAttempt();
        when(execution.execute(any(), any(), any())).thenThrow(new IllegalStateException("workspace gap"));
        sweeper.sweepDeadlines();
        assertThat(pendingFlag(fresh)).isTrue();
        assertThat(pendingFlag(stale)).isTrue();

        // Age only the stale intent by pushing its freeze further back than the window allows.
        Timestamp aged = Timestamp.from(START.minus(properties.maxDispatchAge()).minus(Duration.ofMinutes(1)));
        jdbc.update("UPDATE attempts SET submission_datetime = ?, frozen_recorded_at = ? WHERE attempt_id = ?",
                aged, aged, stale);

        List<PendingDispatch> inside = pending.findPending("", clock.instant().minus(properties.maxDispatchAge()),
                PageRequest.ofSize(50));

        assertThat(inside).extracting(PendingDispatch::getId).contains(fresh).doesNotContain(stale);
        assertThat(pendingFlag(stale)).isTrue();
    }

    @Test
    void anIntentPastItsWindowStopsBeingDispatchedAndKeepsItsFlagAsTheTrail() {
        String id = overdueAttempt();
        when(execution.execute(eq(id), any(), any())).thenThrow(new IllegalStateException("workspace gap"));
        sweeper.sweepDeadlines();
        assertThat(pendingFlag(id)).isTrue();
        clearInvocations(execution, workspace);

        clock.set(START.plus(properties.maxDispatchAge()).plus(Duration.ofMinutes(1)));
        sweeper.sweepDeadlines();

        // No provider read, no dispatch, no error line: the intent is simply no longer selected.
        verify(execution, never()).execute(any(), any(), any());
        verify(workspace, never()).getFilesForAttempt(any(), any());
        assertThat(pendingFlag(id)).isTrue();
    }

    @Test
    void thePendingQueryListsOnlyFrozenAttemptsWithTheIntentInOrderAndWalksWithTheCursor() {
        String first = overdueAttempt();
        String second = overdueAttempt();
        String third = overdueAttempt();
        when(execution.execute(any(), any(), any())).thenThrow(new IllegalStateException("down"));
        sweeper.sweepDeadlines();
        String untouched = fixture.createAttempt("student-open-" + System.nanoTime()).getId();
        List<String> expected = List.of(first, second, third).stream().sorted().toList();

        List<PendingDispatch> page = pending.findPending("", START.minus(Duration.ofDays(1)), PageRequest.ofSize(2));
        List<PendingDispatch> rest = pending.findPending(page.get(1).getId(), START.minus(Duration.ofDays(1)),
                PageRequest.ofSize(2));

        assertThat(page).extracting(PendingDispatch::getId).containsExactlyElementsOf(expected.subList(0, 2));
        assertThat(page.get(0).getSubmittedSha()).isEqualTo(SHA);
        assertThat(page.get(0).getFrozenAt()).isEqualTo(START.minus(Duration.ofMinutes(3)));
        assertThat(rest).extracting(PendingDispatch::getId).containsExactly(expected.get(2));
        assertThat(rest).extracting(PendingDispatch::getId).doesNotContain(untouched);
        assertThat(pending.clear(first)).isEqualTo(1);
        assertThat(pendingFlag(first)).isFalse();
    }

    private String attemptWithLateClose(Instant lateClose) {
        String id = fixture.createAttempt("student-late-" + System.nanoTime()).getId();
        jdbc.update("UPDATE attempts SET deadline = ?, late_close_at = ? WHERE attempt_id = ?",
                Timestamp.from(START.minus(Duration.ofMinutes(3))), Timestamp.from(lateClose), id);
        return id;
    }

    @Test
    void lateAttemptIsNotOverdueBeforeItsLateClose() {
        String id = attemptWithLateClose(START.plus(Duration.ofHours(1)));

        assertThat(overdue.findOverdue(START, Instant.EPOCH, "", org.springframework.data.domain.PageRequest.of(0, 50)))
                .extracting(OverdueAttemptRepository.OverdueAttempt::getId).doesNotContain(id);
    }

    @Test
    void lateAttemptIsOverdueAtItsLateClose() {
        Instant lateClose = START.minus(Duration.ofMinutes(1));
        String id = attemptWithLateClose(lateClose);

        assertThat(overdue.findOverdue(START, Instant.EPOCH, "", org.springframework.data.domain.PageRequest.of(0, 50)))
                .filteredOn(found -> found.getId().equals(id))
                .singleElement().extracting(OverdueAttemptRepository.OverdueAttempt::getDeadline).isEqualTo(lateClose);
    }

    @Test
    void aFreezeOfALongOverdueAttemptIsRetriedWithinTheWindowOfItsRealFreezeTime() {
        String id = fixture.createAttempt("student-outage-" + System.nanoTime()).getId();
        jdbc.update("UPDATE attempts SET deadline = ? WHERE attempt_id = ?",
                Timestamp.from(START.minus(Duration.ofHours(3))), id);
        when(heads.resolveHead(id)).thenReturn(Optional.of(SHA));
        when(execution.execute(eq(id), any(), any())).thenThrow(new IllegalStateException("sandbox down"))
                .thenAnswer(acknowledging());

        sweeper.sweepDeadlines();
        assertThat(pendingFlag(id)).isTrue();

        sweeper.sweepDeadlines();

        assertThat(pendingFlag(id)).isFalse();
        verify(execution, times(2)).execute(eq(id), any(), eq(START.minus(Duration.ofHours(3))));
    }
}
