package ar.edu.utn.frc.tup.p4.assessment.regrade.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.regrade.application.RegradeCopies;
import ar.edu.utn.frc.tup.p4.assessment.regrade.application.RegradeEvaluator;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.AttemptRegrade;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeOutcome;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeSnapshot;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeStatus;
import ar.edu.utn.frc.tup.p4.engine.Verdict;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxClientProperties;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxExecutionNotice;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxExecutionStatus;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxGradingJobPayload;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxResult;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxResultAdapter;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxResultClient;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxResultUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.regrade.application.RegradeEvidenceRecorder;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * The sandbox side of a teacher re-correction: the owned notices close their row once,
 * a notice that is not a re-correction is not claimed, and nothing here writes a correction.
 */
class RegradeResultHandlerTest {

    private static final String EXECUTION = "exec-1";
    private static final UUID REGRADE = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final Instant NOW = Instant.parse("2026-10-21T12:00:00Z");

    private AttemptRegradeRepository regrades;
    private SandboxResultClient resultClient;
    private SandboxResultAdapter adapter;
    private SandboxClientProperties clientProperties;
    private RegradeCopies copies;
    private RegradeEvaluator evaluator;
    private RegradeResultHandler handler;

    @BeforeEach
    void wire() {
        regrades = mock(AttemptRegradeRepository.class);
        resultClient = mock(SandboxResultClient.class);
        adapter = mock(SandboxResultAdapter.class);
        clientProperties = new SandboxClientProperties();
        copies = mock(RegradeCopies.class);
        evaluator = mock(RegradeEvaluator.class);
        handler = new RegradeResultHandler(regrades, resultClient, adapter, clientProperties, copies, evaluator);
    }

    @Test
    void aNoticeOfAnOrdinaryCorrectionIsNotClaimed() {
        when(regrades.findBySandboxExecution(EXECUTION)).thenReturn(Optional.empty());

        assertThat(handler.handleIfRegrade(notice(SandboxExecutionStatus.COMPLETED))).isFalse();

        verifyNoInteractions(resultClient, evaluator);
    }

    @Test
    void aFastNoticeBeforeTheExecutionIsBoundIsClaimedByItsCorrelation() {
        when(regrades.findBySandboxExecution(EXECUTION)).thenReturn(Optional.empty());
        when(regrades.findByRegradeId(REGRADE)).thenReturn(Optional.of(pending()));
        when(regrades.bindSandboxExecution(REGRADE, EXECUTION)).thenReturn(true);

        assertThat(handler.handleIfRegrade(notice(SandboxExecutionStatus.TIMEOUT, "regrade:" + REGRADE))).isTrue();

        verify(regrades).bindSandboxExecution(REGRADE, EXECUTION);
        verify(evaluator).finish(eq(REGRADE), any());
        verify(resultClient, never()).fetchGradingJobResult(anyString());
    }

    @Test
    void aCorrelatedNoticeThatLosesTheBindingRaceIsClaimedButNotEvaluated() {
        when(regrades.findBySandboxExecution(EXECUTION)).thenReturn(Optional.empty());
        when(regrades.findByRegradeId(REGRADE)).thenReturn(Optional.of(pending()));
        when(regrades.bindSandboxExecution(REGRADE, EXECUTION)).thenReturn(false);

        assertThat(handler.handleIfRegrade(notice(SandboxExecutionStatus.COMPLETED, "regrade:" + REGRADE))).isTrue();

        verifyNoInteractions(resultClient, evaluator);
    }

    @Test
    void aNoticeWithARegradeCorrelationButNoRowIsNotClaimed() {
        when(regrades.findBySandboxExecution(EXECUTION)).thenReturn(Optional.empty());
        when(regrades.findByRegradeId(REGRADE)).thenReturn(Optional.empty());

        assertThat(handler.handleIfRegrade(notice(SandboxExecutionStatus.COMPLETED, "regrade:" + REGRADE))).isFalse();

        verify(regrades, never()).bindSandboxExecution(any(), any());
        verifyNoInteractions(resultClient, evaluator);
    }

    @Test
    void aNoticeWithARegradeCorrelationButNoRegisteredSnapshotIsNotClaimed() {
        when(regrades.findBySandboxExecution(EXECUTION)).thenReturn(Optional.empty());
        when(regrades.findByRegradeId(REGRADE)).thenReturn(Optional.of(regrade(RegradeStatus.PENDING, null)));

        assertThat(handler.handleIfRegrade(notice(SandboxExecutionStatus.COMPLETED, "regrade:" + REGRADE))).isFalse();

        verify(regrades, never()).bindSandboxExecution(any(), any());
        verifyNoInteractions(resultClient, evaluator);
    }

    @Test
    void aMalformedRegradeCorrelationIsNotClaimed() {
        when(regrades.findBySandboxExecution(EXECUTION)).thenReturn(Optional.empty());

        assertThat(handler.handleIfRegrade(notice(SandboxExecutionStatus.COMPLETED, "regrade:not-a-uuid"))).isFalse();

        verify(regrades, never()).findByRegradeId(any());
        verifyNoInteractions(resultClient, evaluator);
    }

    @Test
    void aCorrelatedNoticeOfAnAlreadyClosedRegradeChangesNothing() {
        when(regrades.findBySandboxExecution(EXECUTION)).thenReturn(Optional.empty());
        when(regrades.findByRegradeId(REGRADE)).thenReturn(Optional.of(closed()));

        assertThat(handler.handleIfRegrade(notice(SandboxExecutionStatus.COMPLETED, "regrade:" + REGRADE))).isTrue();

        verify(regrades, never()).bindSandboxExecution(any(), any());
        verifyNoInteractions(resultClient, evaluator);
    }

    @Test
    void aCompletedRunOfARegradeIsGradedAndClosesItsRow() {
        when(regrades.findBySandboxExecution(EXECUTION)).thenReturn(Optional.of(pending()));
        SandboxGradingJobPayload body = mock(SandboxGradingJobPayload.class);
        when(resultClient.fetchGradingJobResult(EXECUTION)).thenReturn(body);
        SandboxResult result = mock(SandboxResult.class);
        RunnerResult runner = mock(RunnerResult.class);
        when(result.isGraded()).thenReturn(true);
        when(result.getRunnerResult()).thenReturn(runner);
        when(result.getTestsTotal()).thenReturn(2);
        when(adapter.toResultGradingJob(EXECUTION, body)).thenReturn(result);
        RegradeOutcome graded = RegradeOutcome.finished(RegradeStatus.COMPLETED, new BigDecimal("72.50"),
                Verdict.NOT_PASSED, List.of());
        when(evaluator.evaluate(any(), any(), eq(runner), eq(2), any(), any(), any())).thenReturn(graded);

        assertThat(handler.handleIfRegrade(notice(SandboxExecutionStatus.COMPLETED))).isTrue();

        verify(evaluator).finish(REGRADE, graded);
    }

    @Test
    void theGateOfAGradedRunIsRecordedWithItsEvidenceOnlyWhenOneApplies() {
        RegradeEvidenceRecorder recorder = mock(RegradeEvidenceRecorder.class);
        handler.setEvidenceRecorder(recorder);
        when(regrades.findBySandboxExecution(EXECUTION)).thenReturn(Optional.of(pending()));
        SandboxGradingJobPayload body = mock(SandboxGradingJobPayload.class);
        when(resultClient.fetchGradingJobResult(EXECUTION)).thenReturn(body);
        SandboxResult result = mock(SandboxResult.class);
        RunnerResult runner = mock(RunnerResult.class);
        when(result.isGraded()).thenReturn(true);
        when(result.getRunnerResult()).thenReturn(runner);
        when(result.getTestsTotal()).thenReturn(2);
        when(adapter.toResultGradingJob(EXECUTION, body)).thenReturn(result);
        when(copies.copyOf(any())).thenReturn(List.of());
        when(copies.attemptOf(any())).thenReturn(AttemptEntity.builder().id("attempt-1").build());
        when(evaluator.evaluate(any(), any(), eq(runner), eq(2), any(), any(), any())).thenReturn(
                RegradeOutcome.finished(RegradeStatus.COMPLETED, BigDecimal.ZERO, Verdict.NOT_PASSED, List.of(), false));

        assertThat(handler.handleIfRegrade(notice(SandboxExecutionStatus.COMPLETED))).isTrue();

        verify(recorder).recordTypeGate(REGRADE, false);
    }

    @Test
    void aRunWithoutAnyGateRecordsNoGate() {
        RegradeEvidenceRecorder recorder = mock(RegradeEvidenceRecorder.class);
        handler.setEvidenceRecorder(recorder);
        when(regrades.findBySandboxExecution(EXECUTION)).thenReturn(Optional.of(pending()));
        SandboxGradingJobPayload body = mock(SandboxGradingJobPayload.class);
        when(resultClient.fetchGradingJobResult(EXECUTION)).thenReturn(body);
        SandboxResult result = mock(SandboxResult.class);
        RunnerResult runner = mock(RunnerResult.class);
        when(result.isGraded()).thenReturn(true);
        when(result.getRunnerResult()).thenReturn(runner);
        when(result.getTestsTotal()).thenReturn(2);
        when(adapter.toResultGradingJob(EXECUTION, body)).thenReturn(result);
        when(copies.copyOf(any())).thenReturn(List.of());
        when(copies.attemptOf(any())).thenReturn(AttemptEntity.builder().id("attempt-1").build());
        when(evaluator.evaluate(any(), any(), eq(runner), eq(2), any(), any(), any())).thenReturn(
                RegradeOutcome.finished(RegradeStatus.COMPLETED, BigDecimal.TEN, Verdict.PASSED, List.of()));

        assertThat(handler.handleIfRegrade(notice(SandboxExecutionStatus.COMPLETED))).isTrue();

        verify(recorder, org.mockito.Mockito.never()).recordTypeGate(any(), org.mockito.ArgumentMatchers.anyBoolean());
    }

    @Test
    void aFinishedRunIsHandedToTheEvidenceRecorderBeforeItsRowIsClosed() {
        RegradeEvidenceRecorder recorder = mock(RegradeEvidenceRecorder.class);
        handler.setEvidenceRecorder(recorder);
        when(regrades.findBySandboxExecution(EXECUTION)).thenReturn(Optional.of(pending()));
        SandboxGradingJobPayload body = mock(SandboxGradingJobPayload.class);
        when(resultClient.fetchGradingJobResult(EXECUTION)).thenReturn(body);
        SandboxResult result = mock(SandboxResult.class);
        RunnerResult runner = mock(RunnerResult.class);
        when(result.isGraded()).thenReturn(true);
        when(result.getRunnerResult()).thenReturn(runner);
        when(result.getTestsTotal()).thenReturn(2);
        when(adapter.toResultGradingJob(EXECUTION, body)).thenReturn(result);
        AttemptEntity attempt = AttemptEntity.builder().id("attempt-1").build();
        List<SourceFile> copy = List.of(SourceFile.builder().path("A.java").content("class A {}").build());
        when(copies.copyOf(any())).thenReturn(copy);
        when(copies.attemptOf(any())).thenReturn(attempt);
        RegradeOutcome graded = RegradeOutcome.finished(RegradeStatus.COMPLETED, new BigDecimal("72.50"),
                Verdict.NOT_PASSED, List.of());
        when(evaluator.evaluate(any(), any(), eq(runner), eq(2), any(), any(), any())).thenReturn(graded);

        assertThat(handler.handleIfRegrade(notice(SandboxExecutionStatus.COMPLETED))).isTrue();

        verify(recorder).record(REGRADE, attempt, copy, runner);
        verify(evaluator).finish(REGRADE, graded);
    }

    @Test
    void aTimeoutClosesTheRowAsErrorWithItsReasonWithoutFetchingAResult() {
        when(regrades.findBySandboxExecution(EXECUTION)).thenReturn(Optional.of(pending()));

        assertThat(handler.handleIfRegrade(notice(SandboxExecutionStatus.TIMEOUT))).isTrue();

        verify(evaluator).finish(eq(REGRADE), any());
        verify(resultClient, never()).fetchGradingJobResult(anyString());
        RegradeOutcome closed = closedOutcome();
        assertThat(closed.status()).isEqualTo(RegradeStatus.ERROR);
        assertThat(closed.errorReason()).isEqualTo("TIMEOUT");
    }

    @Test
    void aRepeatedNoticeOfAClosedRegradeChangesNothing() {
        when(regrades.findBySandboxExecution(EXECUTION)).thenReturn(Optional.of(closed()));

        assertThat(handler.handleIfRegrade(notice(SandboxExecutionStatus.COMPLETED))).isTrue();

        verifyNoInteractions(resultClient, evaluator);
    }

    @Test
    void aResultThatIsNotReadableYetLeavesTheRowPending() {
        when(regrades.findBySandboxExecution(EXECUTION)).thenReturn(Optional.of(pending()));
        when(resultClient.fetchGradingJobResult(EXECUTION))
                .thenThrow(new SandboxResultUnavailableException("not yet"));

        assertThat(handler.handleIfRegrade(notice(SandboxExecutionStatus.COMPLETED))).isTrue();

        verify(evaluator, never()).finish(any(), any());
    }

    @Test
    void aSchemaThatCannotCarryARegradeClosesItsRowAsError() {
        clientProperties.setResultSchema("v1");
        when(regrades.findBySandboxExecution(EXECUTION)).thenReturn(Optional.of(pending()));

        assertThat(handler.handleIfRegrade(notice(SandboxExecutionStatus.COMPLETED))).isTrue();

        verify(resultClient, never()).fetchGradingJobResult(anyString());
        assertThat(closedOutcome().errorReason()).isEqualTo(AttemptRegrade.UNSUPPORTED_RESULT_SCHEMA);
    }

    private RegradeOutcome closedOutcome() {
        ArgumentCaptor<RegradeOutcome> captor = ArgumentCaptor.forClass(RegradeOutcome.class);
        verify(evaluator).finish(eq(REGRADE), captor.capture());
        return captor.getValue();
    }

    private static SandboxExecutionNotice notice(SandboxExecutionStatus status) {
        return notice(status, null);
    }

    private static SandboxExecutionNotice notice(SandboxExecutionStatus status, String attemptId) {
        return new SandboxExecutionNotice(EXECUTION, status, attemptId);
    }

    private static AttemptRegrade pending() {
        return regrade(RegradeStatus.PENDING);
    }

    private static AttemptRegrade closed() {
        return regrade(RegradeStatus.COMPLETED);
    }

    private static AttemptRegrade regrade(RegradeStatus status) {
        return regrade(status, new RegradeSnapshot("Acme/regrades", "d".repeat(40)));
    }

    private static AttemptRegrade regrade(RegradeStatus status, RegradeSnapshot snapshot) {
        return new AttemptRegrade(REGRADE, "attempt-1", UUID.randomUUID(), null, "c".repeat(40),
                List.of(UUID.randomUUID()), snapshot, status, null, null, List.of(), null,
                "professor-1", NOW, null);
    }
}
