package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.PendingDispatchRepository;
import ar.edu.utn.frc.tup.p4.enums.CorrectionReason;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidEvaluationRequestException;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.sandbox.FileContent;
import ar.edu.utn.frc.tup.p4.services.AttemptExecutionService;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.util.List;

import static ar.edu.utn.frc.tup.p4.assessment.session.application.DeadlineEvaluationDispatcher.Outcome.ABANDONED;
import static ar.edu.utn.frc.tup.p4.assessment.session.application.DeadlineEvaluationDispatcher.Outcome.ACKNOWLEDGED;
import static ar.edu.utn.frc.tup.p4.assessment.session.application.DeadlineEvaluationDispatcher.Outcome.RETRY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * SES-015: the frozen commit goes to the evaluation like a submit does, a failure never escapes, and
 * only the failure no retry can repair abandons the attempt by clearing its durable intent.
 */
class DeadlineEvaluationDispatcherTest {

    private static final Instant FROZEN_AT = Instant.parse("2026-10-09T12:00:00Z");

    private final WorkspaceService workspace = mock(WorkspaceService.class);
    private final AttemptExecutionService execution = mock(AttemptExecutionService.class);
    private final SessionMetrics metrics = mock(SessionMetrics.class);
    private final EngineCorrectionJpaRepository corrections = mock(EngineCorrectionJpaRepository.class);
    private final PendingDispatchRepository pending = mock(PendingDispatchRepository.class);
    private final DeadlineEvaluationDispatcher dispatcher =
            new DeadlineEvaluationDispatcher(workspace, execution, corrections, pending, metrics);

    @BeforeEach
    void theSandboxAcknowledgesTheSecondLookByDefault() {
        // false before the dispatch, true after it: the usual "dispatch then acknowledged" sequence.
        when(corrections.existsAcknowledgedEvaluation("attempt-1")).thenReturn(false, true);
    }

    @Test
    @SuppressWarnings("unchecked")
    void itReadsTheTreeOfTheFrozenCommitAndDispatchesIt() {
        when(workspace.getFilesForAttempt("attempt-1", "sha-1")).thenReturn(List.of(
                new WorkspaceFile("template/starter/Main.java", "class Main {}")));

        assertThat(dispatcher.dispatch("attempt-1", "sha-1", FROZEN_AT)).isEqualTo(ACKNOWLEDGED);

        ArgumentCaptor<List<FileContent>> files = ArgumentCaptor.forClass(List.class);
        verify(execution).execute(org.mockito.ArgumentMatchers.eq("attempt-1"), files.capture(),
                org.mockito.ArgumentMatchers.eq(FROZEN_AT));
        assertThat(files.getValue()).extracting(FileContent::getPath, FileContent::getContent)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("template/starter/Main.java", "class Main {}"));
    }

    @Test
    void aFailureReadingTheTreeIsCountedAndNeverThrown() {
        when(workspace.getFilesForAttempt("attempt-1", "sha-1")).thenThrow(new IllegalStateException("down"));

        assertThat(dispatcher.dispatch("attempt-1", "sha-1", FROZEN_AT)).isEqualTo(RETRY);

        verify(metrics).sweepFailed("deadline-dispatch");
    }

    @Test
    void aFailureOfTheEngineIsCountedAndNeverThrown() {
        when(workspace.getFilesForAttempt("attempt-1", "sha-1")).thenReturn(List.of());
        when(execution.execute(any(), any(), any())).thenThrow(new IllegalStateException("engine down"));

        assertThat(dispatcher.dispatch("attempt-1", "sha-1", FROZEN_AT)).isEqualTo(RETRY);

        verify(metrics).sweepFailed("deadline-dispatch");
    }

    @Test
    void anAcknowledgedDispatchClearsTheDurableIntent() {
        when(workspace.getFilesForAttempt("attempt-1", "sha-1")).thenReturn(List.of());

        assertThat(dispatcher.dispatch("attempt-1", "sha-1", FROZEN_AT)).isEqualTo(ACKNOWLEDGED);

        verify(pending).clear("attempt-1");
    }

    @Test
    void aDispatchTheSandboxStillDidNotTakeKeepsTheIntentForTheNextSweep() {
        when(workspace.getFilesForAttempt("attempt-1", "sha-1")).thenReturn(List.of());
        when(corrections.existsAcknowledgedEvaluation("attempt-1")).thenReturn(false);

        assertThat(dispatcher.dispatch("attempt-1", "sha-1", FROZEN_AT)).isEqualTo(RETRY);

        verify(execution).execute(any(), any(), any());
        verify(pending, never()).clear(any());
    }

    @Test
    void aFailureReadingTheTreeKeepsTheIntentForTheNextSweep() {
        when(workspace.getFilesForAttempt("attempt-1", "sha-1")).thenThrow(new IllegalStateException("down"));

        dispatcher.dispatch("attempt-1", "sha-1", FROZEN_AT);

        verify(pending, never()).clear(any());
    }

    @Test
    void aFailureOfTheEngineKeepsTheIntentForTheNextSweep() {
        when(workspace.getFilesForAttempt("attempt-1", "sha-1")).thenReturn(List.of());
        when(execution.execute(any(), any(), any())).thenThrow(new IllegalStateException("engine down"));

        dispatcher.dispatch("attempt-1", "sha-1", FROZEN_AT);

        verify(pending, never()).clear(any());
    }

    @Test
    void anAcknowledgedEvaluationIsNeverSentAgain() {
        when(corrections.existsAcknowledgedEvaluation("attempt-1")).thenReturn(true);

        assertThat(dispatcher.dispatch("attempt-1", "sha-1", FROZEN_AT)).isEqualTo(ACKNOWLEDGED);

        verifyNoInteractions(workspace, execution);
        verify(pending).clear("attempt-1");
    }

    @Test
    void aSolutionTheEngineRejectsAsInvalidIsNotRetriedForeverTheIntentIsClearedWithItsReason() {
        when(workspace.getFilesForAttempt("attempt-1", "sha-1")).thenReturn(List.of());
        when(execution.execute(any(), any(), any()))
                .thenThrow(new InvalidEvaluationRequestException("The solution has more than 50 files"));

        assertThat(dispatcher.dispatch("attempt-1", "sha-1", FROZEN_AT)).isEqualTo(ABANDONED);

        verify(pending).clear("attempt-1");
        verify(metrics).sweepFailed("deadline-dispatch-invalid");
    }

    @Test
    void anAttemptClosedBecauseItsWebStackCouldNotTravelClearsTheIntentInsteadOfEvaluatingAgain() {
        when(corrections.existsAcknowledgedEvaluation("attempt-1")).thenReturn(false);
        when(corrections.existsByAttemptIdAndStatusAndReason("attempt-1", EngineCorrectionStatus.ERROR,
                CorrectionReason.WEB_STACK_NOT_DISPATCHABLE)).thenReturn(true);

        assertThat(dispatcher.dispatch("attempt-1", "sha-1", FROZEN_AT)).isEqualTo(ABANDONED);

        verifyNoInteractions(workspace, execution);
        verify(pending).clear("attempt-1");
        verify(metrics).sweepFailed("deadline-dispatch-not-dispatchable");
    }

    @Test
    void aNotConfiguredWorkspaceKeepsTheIntentSoConfiguringItLaterRecoversTheAttempt() {
        // First look: no workspace yet, so nothing was stored for the attempt either.
        when(workspace.getFilesForAttempt("attempt-1", "sha-1"))
                .thenThrow(new WorkspaceNotConfiguredException("The Git workspace of cohort c1 is not configured"))
                .thenReturn(List.of());
        when(corrections.existsAcknowledgedEvaluation("attempt-1")).thenReturn(false, false, true);

        assertThat(dispatcher.dispatch("attempt-1", "sha-1", FROZEN_AT)).isEqualTo(RETRY);

        // The intent is the only trail left: with no correction stored, clearing it would leave the
        // attempt with nothing the partial-correction sweeper could recover.
        verify(pending, never()).clear(any());
        verify(metrics).sweepFailed("deadline-dispatch-unconfigured");

        // Once the workspace is configured the next sweep hands the solution over and clears it.
        assertThat(dispatcher.dispatch("attempt-1", "sha-1", FROZEN_AT)).isEqualTo(ACKNOWLEDGED);

        verify(execution).execute(org.mockito.ArgumentMatchers.eq("attempt-1"), any(),
                org.mockito.ArgumentMatchers.eq(FROZEN_AT));
        verify(pending).clear("attempt-1");
    }

    @Test
    void aFailureClearingTheIntentIsCountedAndTheNextSweepFindsTheAcknowledgement() {
        when(workspace.getFilesForAttempt("attempt-1", "sha-1")).thenReturn(List.of());
        when(pending.clear("attempt-1")).thenThrow(new IllegalStateException("db"));

        assertThat(dispatcher.dispatch("attempt-1", "sha-1", FROZEN_AT)).isEqualTo(RETRY);

        verify(metrics).sweepFailed("deadline-dispatch");
    }
}
