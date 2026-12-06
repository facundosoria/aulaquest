package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionScope;
import ar.edu.utn.frc.tup.p4.dtos.AttemptExecutionResponse;
import ar.edu.utn.frc.tup.p4.engine.EngineResultStatus;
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
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.stubbing.Answer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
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
 * A manual submit leaves the same durable dispatch intent as the deadline freeze, on H2: when the
 * hand-over to the engine fails the attempt stays frozen with {@code dispatch_pending}, and the next
 * sweep dispatches it again without freezing it a second time or publishing its events again. The real
 * submit, freeze, dispatcher, repositories and sweeper run; only the provider tree, the engine and the
 * event bus are mocked.
 */
@SpringBootTest(properties = {
        "app.assessment.enabled=true",
        "app.assessment.mock.enabled=true",
        "app.assessment.pairing-pepper-ref=inline:test-pepper"})
class ManualSubmitDispatchRetryIntegrationTest {

    private static final String HEAD = "b".repeat(40);

    private static final List<WorkspaceFile> TREE = List.of(new WorkspaceFile("src/Main.java", "class Main {}"));

    @Autowired
    private AssessmentSubmitService submitService;

    @Autowired
    private DeadlineFreezeSweeper sweeper;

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
    private WorkspaceService workspace;

    @MockitoBean
    private AttemptExecutionService execution;

    @MockitoBean
    private EngineCorrectionJpaRepository corrections;

    @MockitoBean
    private SessionEvents sessionEvents;

    @MockitoBean
    private EventPublisher publisher;

    private AttemptFixture fixture;

    @BeforeEach
    void setUp() {
        fixture = new AttemptFixture(languages, profiles, challengeTypes, challenges, attempts);
        jdbc.update("UPDATE attempts SET deadline = NULL, dispatch_pending = false");
        reset(workspace, execution, corrections);
        clearInvocations(publisher, sessionEvents);
        when(workspace.getFilesForAttempt(any(), any())).thenReturn(TREE);
        acknowledged.clear();
        when(corrections.existsAcknowledgedEvaluation(any()))
                .thenAnswer(invocation -> acknowledged.contains(invocation.<String>getArgument(0)));
        when(execution.execute(any(), any(), any())).thenAnswer(acknowledging());
    }

    /** The attempts whose hand-over the Sandbox acknowledged: a final correction or a run id exists. */
    private final Set<String> acknowledged = ConcurrentHashMap.newKeySet();

    private Answer<AttemptExecutionResponse> acknowledging() {
        return invocation -> {
            // Stubbing another attempt calls this answer with matcher placeholders: ignore them.
            if (invocation.getArgument(0) != null) {
                acknowledged.add(invocation.getArgument(0));
            }
            return AttemptExecutionResponse.builder().status(EngineResultStatus.PARTIAL_PENDING).build();
        };
    }

    private static AttemptExecutionResponse partialWithoutSandboxRun() {
        return AttemptExecutionResponse.builder().status(EngineResultStatus.PARTIAL_PENDING).build();
    }

    private String openAttempt() {
        String id = fixture.createAttempt("student-" + System.nanoTime()).getId();
        when(workspace.resolveDeliveryHeadSha(id)).thenReturn(Optional.of(HEAD));
        return id;
    }

    private SessionPrincipal principal(String attemptId) {
        return new SessionPrincipal(UUID.randomUUID(), attemptId, "student", "key", "spki",
                Set.of(SessionScope.SUBMIT));
    }

    private boolean pendingFlag(String id) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT dispatch_pending FROM attempts WHERE attempt_id = ?", Boolean.class, id));
    }

    @Test
    void anAcknowledgedManualDispatchLeavesNoIntent() {
        String id = openAttempt();

        AssessmentSubmitResult result = submitService.submit(principal(id), id);

        assertThat(result.dispatchStatus()).isNotEqualTo(AssessmentSubmitResult.DISPATCH_FAILED);
        verify(execution).execute(eq(id), any(), any());
        assertThat(pendingFlag(id)).isFalse();
    }

    @Test
    void anUnreachableSandboxKeepsTheIntentEvenThoughThePartialCorrectionIsStored() {
        String id = openAttempt();
        // The real asynchronous evaluation stores the PARTIAL correction before handing the solution
        // to the Sandbox, but an outage leaves it without a run id: that is not an acknowledgement.
        when(execution.execute(eq(id), any(), any())).thenReturn(partialWithoutSandboxRun());

        AssessmentSubmitResult result = submitService.submit(principal(id), id);

        assertThat(result.dispatchStatus()).isEqualTo(EngineResultStatus.PARTIAL_PENDING.name());
        assertThat(pendingFlag(id)).isTrue();
    }

    @Test
    void theSweepHandsTheSolutionOverOnceTheSandboxIsBackWithoutRefreezingOrRepublishing() {
        String id = openAttempt();
        when(execution.execute(eq(id), any(), any())).thenReturn(partialWithoutSandboxRun())
                .thenAnswer(acknowledging());
        AssessmentSubmitResult result = submitService.submit(principal(id), id);
        assertThat(pendingFlag(id)).isTrue();

        sweeper.sweepDeadlines();

        assertThat(pendingFlag(id)).isFalse();
        verify(execution, times(2)).execute(eq(id), any(), any());
        ArgumentCaptor<AttemptFinalizedPayload> finalized = ArgumentCaptor.forClass(AttemptFinalizedPayload.class);
        verify(publisher, times(1)).publishAttemptFinalized(finalized.capture());
        assertThat(finalized.getValue().getAttemptId()).isEqualTo(id);
        assertThat(finalized.getValue().getSubmittedAt()).isEqualTo(result.frozenAt());
        verify(sessionEvents, times(1)).append(any(), any(), any());

        sweeper.sweepDeadlines();

        verify(execution, times(2)).execute(eq(id), any(), any());
    }

    @Test
    void anAcknowledgedHandOverIsNeverDispatchedAgainByTheSweep() {
        String id = openAttempt();
        submitService.submit(principal(id), id);
        jdbc.update("UPDATE attempts SET dispatch_pending = true WHERE attempt_id = ?", id);

        sweeper.sweepDeadlines();

        assertThat(pendingFlag(id)).isFalse();
        verify(execution, times(1)).execute(eq(id), any(), any());
    }

    @Test
    void aFailedManualDispatchLeavesTheIntentAndTheNextSweepRetriesItWithoutRefreezingOrRepublishing() {
        String id = openAttempt();
        when(execution.execute(eq(id), any(), any())).thenThrow(new IllegalStateException("engine down"))
                .thenAnswer(acknowledging());

        AssessmentSubmitResult result = submitService.submit(principal(id), id);

        assertThat(result.dispatchStatus()).isEqualTo(AssessmentSubmitResult.DISPATCH_FAILED);
        assertThat(pendingFlag(id)).isTrue();
        Object frozenAt = jdbc.queryForObject("SELECT submission_datetime FROM attempts WHERE attempt_id = ?",
                Object.class, id);

        sweeper.sweepDeadlines();

        assertThat(pendingFlag(id)).isFalse();
        verify(execution, times(2)).execute(eq(id), any(), any());
        assertThat(jdbc.queryForObject("SELECT submission_datetime FROM attempts WHERE attempt_id = ?",
                Object.class, id)).isEqualTo(frozenAt);
        ArgumentCaptor<AttemptFinalizedPayload> finalized = ArgumentCaptor.forClass(AttemptFinalizedPayload.class);
        verify(publisher, times(1)).publishAttemptFinalized(finalized.capture());
        assertThat(finalized.getValue().getAttemptId()).isEqualTo(id);
        assertThat(finalized.getValue().getSubmittedAt()).isEqualTo(result.frozenAt());
        verify(sessionEvents, times(1)).append(any(), any(), any());
    }

    @Test
    void anIntentThatKeepsFailingStaysForTheFollowingSweeps() {
        String id = openAttempt();
        when(execution.execute(eq(id), any(), any())).thenThrow(new IllegalStateException("down"));
        AssessmentSubmitResult result = submitService.submit(principal(id), id);

        sweeper.sweepDeadlines();
        sweeper.sweepDeadlines();

        assertThat(pendingFlag(id)).isTrue();
        verify(execution, times(3)).execute(eq(id), any(), any());
        ArgumentCaptor<AttemptFinalizedPayload> finalized = ArgumentCaptor.forClass(AttemptFinalizedPayload.class);
        verify(publisher, times(1)).publishAttemptFinalized(finalized.capture());
        assertThat(finalized.getValue().getAttemptId()).isEqualTo(id);
        assertThat(finalized.getValue().getSubmittedAt()).isEqualTo(result.frozenAt());
    }

    @Test
    void aSubmitThatCannotFreezeLeavesNoIntent() {
        String id = fixture.createAttempt("student-" + System.nanoTime()).getId();
        when(workspace.resolveDeliveryHeadSha(id)).thenReturn(Optional.empty());

        try {
            submitService.submit(principal(id), id);
        } catch (RuntimeException expected) {
            assertThat(expected).isNotNull();
        }

        assertThat(pendingFlag(id)).isFalse();
        verify(execution, never()).execute(any(), any(), any());
    }
}
