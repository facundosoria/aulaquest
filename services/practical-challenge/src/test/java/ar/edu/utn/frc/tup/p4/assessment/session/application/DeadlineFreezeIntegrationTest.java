package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.application.DeadlineFreezeService.Outcome;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptClose;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionEndReason;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AttemptCloseAdapter;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.events.kafka.AttemptFinalizedPayload;
import ar.edu.utn.frc.tup.p4.events.kafka.EventPublisher;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeTypeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LanguageJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;
import ar.edu.utn.frc.tup.p4.support.Concurrently;
import ar.edu.utn.frc.tup.p4.support.MutableClock;
import ar.edu.utn.frc.tup.p4.workspace.application.AttemptBranchHeadResolver;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * SES-015 and SES-016 end to end on H2: the real sweeper, freeze, repositories and locking, with a
 * fixed clock and the provider and the evaluation dispatch mocked.
 */
@SpringBootTest(properties = {
        "app.assessment.enabled=true",
        "app.assessment.mock.enabled=true",
        "app.assessment.pairing-pepper-ref=inline:test-pepper",
        "app.assessment.deadline-freeze.batch-size=2"})
class DeadlineFreezeIntegrationTest {

    private static final Instant START = Instant.parse("2026-10-09T12:00:00Z");

    @Autowired
    private DeadlineFreezeSweeper sweeper;

    @Autowired
    private DeadlineFreezeService freezeService;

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
    private DeadlineEvaluationDispatcher dispatcher;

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

    DeadlineFreezeSweeper sweeper() {
        return sweeper;
    }

    private AttemptFixture fixture;

    @BeforeEach
    void setUp() {
        clock.set(START);
        fixture = new AttemptFixture(languages, profiles, challengeTypes, challenges, attempts);
        jdbc.update("UPDATE attempts SET deadline = NULL, dispatch_pending = false");
        clearInvocations(publisher, dispatcher);
        // the mocked dispatcher plays a Sandbox that acknowledges: it clears the durable intent
        when(dispatcher.dispatch(any(), any(), any())).thenAnswer(call -> {
            jdbc.update("UPDATE attempts SET dispatch_pending = false WHERE attempt_id = ?",
                    (String) call.getArgument(0));
            return DeadlineEvaluationDispatcher.Outcome.ACKNOWLEDGED;
        });
    }

    private String attemptDueAt(Instant deadline) {
        String id = fixture.createAttempt("student-" + System.nanoTime()).getId();
        jdbc.update("UPDATE attempts SET deadline = ? WHERE attempt_id = ?", Timestamp.from(deadline), id);
        return id;
    }

    private Map<String, Object> row(String id) {
        return jdbc.queryForMap("SELECT submitted_sha, submission_datetime, freeze_mode, freeze_head_source "
                + "FROM attempts WHERE attempt_id = ?", id);
    }

    private static Instant instantOf(Object column) {
        return column instanceof Timestamp timestamp ? timestamp.toInstant() : ((OffsetDateTime) column).toInstant();
    }

    @Test
    void theSweeperIsWiredWhenTheAssessmentIsEnabled() {
        assertThat(sweeper).isNotNull();
    }

    @Test
    void anOverdueAttemptIsFrozenOnceWithTheProviderHeadAndEvaluated() {
        Instant deadline = START.minus(Duration.ofMinutes(3));
        String id = attemptDueAt(deadline);
        when(heads.resolveHead(id)).thenReturn(Optional.of("a".repeat(40)));

        sweeper.sweepDeadlines();
        sweeper.sweepDeadlines();

        Map<String, Object> frozen = row(id);
        assertThat(frozen.get("submitted_sha")).isEqualTo("a".repeat(40));
        assertThat(frozen.get("freeze_mode")).isEqualTo("AUTO_DEADLINE");
        assertThat(frozen.get("freeze_head_source")).isEqualTo("PROVIDER_HEAD");
        assertThat(instantOf(frozen.get("submission_datetime"))).isEqualTo(deadline);
        verify(publisher, times(1)).publishAttemptFinalized(new AttemptFinalizedPayload(id, deadline));
        verify(dispatcher, times(1)).dispatch(id, "a".repeat(40), deadline);
    }

    @Test
    void afterTheFreezeTheAttemptCloseIsExpiredAtTheDeadline() {
        Instant deadline = START.minus(Duration.ofMinutes(3));
        String id = attemptDueAt(deadline);
        when(heads.resolveHead(id)).thenReturn(Optional.empty());

        sweeper.sweepDeadlines();

        AttemptEntity frozen = attempts.findById(id).orElseThrow();
        AttemptCloseAdapter close = new AttemptCloseAdapter(a -> Optional.of(deadline), clock);
        assertThat(close.closeOf(frozen)).contains(new AttemptClose(deadline, SessionEndReason.EXPIRED));
        assertThat(row(id).get("submitted_sha")).isNull();
        assertThat(row(id).get("freeze_head_source")).isEqualTo("NO_COMMIT");
        verify(dispatcher, never()).dispatch(any(), any(), any());
    }

    @Test
    void anAttemptBeforeItsDeadlineIsLeftOpen() {
        String id = attemptDueAt(START.plusSeconds(60));

        sweeper.sweepDeadlines();

        assertThat(row(id).get("submission_datetime")).isNull();
        verify(publisher, never()).publishAttemptFinalized(any());
    }

    @Test
    void anAttemptSubmittedBeforeTheDeadlineKeepsItsSubmission() {
        String id = attemptDueAt(START.minus(Duration.ofMinutes(3)));
        Instant submittedAt = START.minus(Duration.ofMinutes(10));
        jdbc.update("UPDATE attempts SET submission_datetime = ?, submitted_sha = 'submitted' WHERE attempt_id = ?",
                Timestamp.from(submittedAt), id);

        sweeper.sweepDeadlines();

        Map<String, Object> kept = row(id);
        assertThat(kept.get("submitted_sha")).isEqualTo("submitted");
        assertThat(kept.get("freeze_mode")).isNull();
        verify(publisher, never()).publishAttemptFinalized(any());
    }

    @Test
    void whenTheProviderFailsTheAttemptStaysOpenAndIsFrozenByALaterSweep() {
        String id = attemptDueAt(START.minus(Duration.ofMinutes(3)));
        jdbc.update("UPDATE attempts SET head_sha = ? WHERE attempt_id = ?", "b".repeat(40), id);
        when(heads.resolveHead(id)).thenThrow(new ProviderTransientException("down"));

        sweeper.sweepDeadlines();

        Map<String, Object> open = row(id);
        assertThat(open.get("submission_datetime")).isNull();
        assertThat(open.get("submitted_sha")).isNull();
        assertThat(open.get("freeze_mode")).isNull();
        verify(publisher, never()).publishAttemptFinalized(any());

        doReturn(Optional.of("c".repeat(40))).when(heads).resolveHead(id);
        sweeper.sweepDeadlines();

        Map<String, Object> frozen = row(id);
        assertThat(frozen.get("submitted_sha")).isEqualTo("c".repeat(40));
        assertThat(frozen.get("freeze_head_source")).isEqualTo("PROVIDER_HEAD");
    }

    @Test
    void aFailingAttemptNeverBlocksTheOthersAndAllBatchesAreWalked() {
        Instant deadline = START.minus(Duration.ofMinutes(3));
        List<String> ids = List.of(attemptDueAt(deadline), attemptDueAt(deadline), attemptDueAt(deadline),
                attemptDueAt(deadline), attemptDueAt(deadline));
        ids.forEach(id -> when(heads.resolveHead(id)).thenReturn(Optional.of("c".repeat(40))));
        String broken = ids.get(1);
        doThrow(new IllegalStateException("engine down")).when(dispatcher).dispatch(eq(broken), any(), any());

        sweeper.sweepDeadlines();

        assertThat(ids).allSatisfy(id -> assertThat(row(id).get("freeze_mode")).isEqualTo("AUTO_DEADLINE"));
        verify(publisher, times(ids.size())).publishAttemptFinalized(any());
    }

    @Test
    void twoConcurrentRunsFreezeAndPublishExactlyOnce() throws Exception {
        String id = attemptDueAt(START.minus(Duration.ofMinutes(3)));
        when(heads.resolveHead(id)).thenReturn(Optional.of("d".repeat(40)));

        List<Object> outcomes = Concurrently.run(4, () -> freezeService.freezeIfDue(id, START));

        assertThat(outcomes).filteredOn(outcome -> outcome == Outcome.FROZEN).hasSize(1);
        assertThat(outcomes).filteredOn(outcome -> outcome == Outcome.ALREADY_FROZEN).hasSize(3);
        verify(publisher, times(1)).publishAttemptFinalized(new AttemptFinalizedPayload(id, START.minus(Duration.ofMinutes(3))));
        verify(dispatcher, times(1)).dispatch(id, "d".repeat(40), START.minus(Duration.ofMinutes(3)));
    }

    @Test
    void aRunWhileAnotherRunsInTheSameInstanceIsANoOp() throws Exception {
        String id = attemptDueAt(START.minus(Duration.ofMinutes(3)));
        when(heads.resolveHead(id)).thenReturn(Optional.of("e".repeat(40)));

        Concurrently.run(4, () -> {
            sweeper.sweepDeadlines();
            return null;
        });

        verify(publisher, times(1)).publishAttemptFinalized(new AttemptFinalizedPayload(id, START.minus(Duration.ofMinutes(3))));
    }
}
