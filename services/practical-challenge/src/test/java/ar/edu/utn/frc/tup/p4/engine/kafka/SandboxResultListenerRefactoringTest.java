package ar.edu.utn.frc.tup.p4.engine.kafka;

import ar.edu.utn.frc.tup.p4.assessment.regrade.infrastructure.RegradeResultHandler;
import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringBaselineService;
import ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineOutcome;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringPreviewRecoveryRequested;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringPreviewService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SandboxResultListenerRefactoringTest {

    private static final String EXECUTION = "0b9f4c1e-5a51-4c1f-9b53-3f1b7d2c9a10";

    @Mock
    private EngineKafkaProperties kafkaProperties;
    @Mock
    private SandboxClientProperties clientProperties;
    @Mock
    private SandboxResultAdapter adapter;
    @Mock
    private SandboxResultClient resultClient;
    @Mock
    private SandboxResultProcessor processor;
    @Mock
    private RegradeResultHandler regradeResults;
    @Mock
    private RefactoringBaselineService baselines;
    @Mock
    private RefactoringPreviewService previews;

    @Test
    void aTimedOutBaselineWithoutCorrelationFailsByExecutionId() {
        SandboxResultListener listener = listener();
        listener.setRefactoringBaselines(baselines);
        SandboxExecutionNotice notice = new SandboxExecutionNotice(EXECUTION, SandboxExecutionStatus.TIMEOUT, null);
        when(adapter.toNotice(any())).thenReturn(notice);
        when(regradeResults.handleIfRegrade(notice)).thenReturn(false);
        when(baselines.isAwaiting(EXECUTION)).thenReturn(true);

        listener.onEvent(event());

        verify(baselines).recordFailureByExecutionId(EXECUTION, BaselineOutcome.CUT_SHORT);
    }

    @Test
    void aTimedOutPreviewWithoutCorrelationCompletesByExecutionId() {
        SandboxResultListener listener = listener();
        listener.setRefactoringPreviews(previews);
        SandboxExecutionNotice notice = new SandboxExecutionNotice(EXECUTION, SandboxExecutionStatus.TIMEOUT, null);
        when(adapter.toNotice(any())).thenReturn(notice);
        when(regradeResults.handleIfRegrade(notice)).thenReturn(false);
        when(previews.isAwaiting(EXECUTION)).thenReturn(true);
        when(previews.recordOutcomeByCorrelation(null, EXECUTION,
                ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineOutcome.failed(
                        BaselineOutcome.CUT_SHORT))).thenReturn(false);

        listener.onEvent(event());

        verify(previews).recordAnswer(eq(EXECUTION), any(
                ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineOutcome.class));
    }

    @Test
    void anUngradedCompletedPreviewWithoutCorrelationCompletesByExecutionId() {
        SandboxResultListener listener = listener();
        listener.setRefactoringPreviews(previews);
        SandboxExecutionNotice notice = new SandboxExecutionNotice(EXECUTION, SandboxExecutionStatus.COMPLETED, null);
        when(adapter.toNotice(any())).thenReturn(notice);
        when(regradeResults.handleIfRegrade(notice)).thenReturn(false);
        when(previews.isAwaiting(EXECUTION)).thenReturn(true);
        when(adapter.toResultGradingJob(eq(EXECUTION), any())).thenReturn(SandboxResult.builder()
                .sandboxExecutionId(EXECUTION).ungradedFeedback("boom").build());
        when(previews.recordOutcomeByCorrelation(org.mockito.ArgumentMatchers.nullable(String.class),
                org.mockito.ArgumentMatchers.nullable(String.class), any())).thenReturn(false);

        listener.onEvent(event());

        verify(previews).recordAnswer(eq(EXECUTION), any(
                ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineOutcome.class));
    }

    @Test
    void aRecoveredPreviewIsCompletedByExecutionId() {
        SandboxResultListener listener = listener();
        listener.setRefactoringPreviews(previews);
        when(adapter.toResultGradingJob(eq(EXECUTION), any())).thenReturn(SandboxResult.builder()
                .sandboxExecutionId(EXECUTION)
                .runnerResult(RunnerResult.of(null, List.of(
                        CaseResult.builder().caseId("T#a").passed(true).build())))
                .build());

        listener.onRefactoringPreviewRecoveryRequested(
                new RefactoringPreviewRecoveryRequested("preview-1", EXECUTION));

        verify(previews).recordAnswer(eq(EXECUTION), any(RunnerResult.class));
    }

    @Test
    void aLostRefactoringPreviewThatFailedToCompileIsRecoveredAsTerminal() {
        SandboxResultListener listener = listener();
        listener.setRefactoringPreviews(previews);
        when(adapter.toResultGradingJob(eq(EXECUTION), any())).thenReturn(SandboxResult.builder()
                .sandboxExecutionId(EXECUTION)
                .runnerResult(RunnerResult.of("Foo.java:3: error: ';' expected", List.of()))
                .build());

        listener.onRefactoringPreviewRecoveryRequested(
                new RefactoringPreviewRecoveryRequested("preview-1", EXECUTION));

        verify(previews).recordAnswer(eq(EXECUTION), any(RunnerResult.class));
    }

    @Test
    void aLostBugFixPreviewNoticeIsRecoveredUsingThePersistedExecution() {
        var bugFixPreviews = org.mockito.Mockito.mock(
                ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewService.class);
        var listener = listener();
        listener.setBugFixPreviews(bugFixPreviews);
        var result = SandboxResult.builder().sandboxExecutionId(EXECUTION)
                .runnerResult(RunnerResult.of(null, List.of(
                        CaseResult.builder().caseId("HiddenTest#detectsBug").passed(false).build())))
                .build();
        when(adapter.toResultGradingJob(eq(EXECUTION), any())).thenReturn(result);
        listener.onBugFixPreviewRecoveryRequested(
                new ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewRecoveryRequested("preview-1", EXECUTION));
        verify(bugFixPreviews).recordSandboxAnswerByCorrelation("bug-fix-preview:preview-1", result);
    }

    private SandboxResultListener listener() {
        lenient().when(kafkaProperties.getResultEventType()).thenReturn("EXECUTION_COMPLETED");
        return new SandboxResultListener(kafkaProperties, clientProperties, adapter, resultClient, processor,
                regradeResults);
    }

    private static EventEnvelope<SandboxExecutionCompletedPayload> event() {
        return new EventEnvelope<>(UUID.randomUUID(), "EXECUTION_COMPLETED", 1, Instant.now(), "test",
                new SandboxExecutionCompletedPayload());
    }
}
