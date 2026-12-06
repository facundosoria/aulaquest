package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.dtos.AttemptExecutionResponse;
import ar.edu.utn.frc.tup.p4.engine.EngineResultStatus;
import ar.edu.utn.frc.tup.p4.events.kafka.EventPublisher;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeTypeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LanguageJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.services.AttemptExecutionService;
import ar.edu.utn.frc.tup.p4.services.SubmitService;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.stubbing.Answer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The retry of a manual dispatch does not depend on {@code app.assessment.enabled}: with the environment
 * off, an attempt frozen by the editor route whose hand-over failed is still dispatched by the next sweep.
 */
@SpringBootTest(properties = "app.assessment.enabled=false")
class ManualSubmitDispatchRetryFlagOffIntegrationTest {

    private static final String HEAD = "c".repeat(40);

    @Autowired
    private SubmitService submits;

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
    private EventPublisher publisher;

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
    void theSandboxAcknowledgesOnlyWhatTheEngineHandedOver() {
        acknowledged.clear();
        when(corrections.existsAcknowledgedEvaluation(any()))
                .thenAnswer(invocation -> acknowledged.contains(invocation.<String>getArgument(0)));
    }

    @Test
    void theSweepRetriesAManualDispatchEvenWithTheAssessmentEnvironmentOff() {
        String id = new AttemptFixture(languages, profiles, challengeTypes, challenges, attempts)
                .createAttempt("student-" + System.nanoTime()).getId();
        List<WorkspaceFile> tree = List.of(new WorkspaceFile("src/Main.java", "class Main {}"));
        when(workspace.getFilesForAttempt(any(), any())).thenReturn(tree);
        when(execution.execute(eq(id), any(), any())).thenThrow(new IllegalStateException("engine down"))
                .thenAnswer(acknowledging());
        Instant frozenAt = submits.freezeDelivery(id, HEAD);
        assertThatThrownBy(() -> submits.dispatchFrozen(id, tree, frozenAt))
                .isInstanceOf(IllegalStateException.class);
        assertThat(pendingFlag(id)).isTrue();

        sweeper.sweepDeadlines();

        assertThat(pendingFlag(id)).isFalse();
        verify(execution, times(2)).execute(eq(id), any(), any());
    }

    @Test
    void anUnreachableSandboxKeepsTheIntentAndTheSweepClearsItOnceTheSandboxTookTheSolution() {
        String id = new AttemptFixture(languages, profiles, challengeTypes, challenges, attempts)
                .createAttempt("student-" + System.nanoTime()).getId();
        List<WorkspaceFile> tree = List.of(new WorkspaceFile("src/Main.java", "class Main {}"));
        when(workspace.getFilesForAttempt(any(), any())).thenReturn(tree);
        // The PARTIAL correction is stored but carries no Sandbox run id: not an acknowledgement.
        when(execution.execute(eq(id), any(), any())).thenReturn(AttemptExecutionResponse.builder()
                .status(EngineResultStatus.PARTIAL_PENDING).build()).thenAnswer(acknowledging());
        Instant frozenAt = submits.freezeDelivery(id, HEAD);

        submits.dispatchFrozen(id, tree, frozenAt);

        assertThat(pendingFlag(id)).isTrue();

        sweeper.sweepDeadlines();

        assertThat(pendingFlag(id)).isFalse();
        verify(execution, times(2)).execute(eq(id), any(), any());
    }

    private boolean pendingFlag(String id) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT dispatch_pending FROM attempts WHERE attempt_id = ?", Boolean.class, id));
    }
}
