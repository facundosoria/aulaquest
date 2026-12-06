package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.PendingDispatchRepository;
import ar.edu.utn.frc.tup.p4.dtos.AttemptExecutionResponse;
import ar.edu.utn.frc.tup.p4.dtos.SubmitResponse;
import ar.edu.utn.frc.tup.p4.engine.EngineResultStatus;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptAlreadyExecutedException;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.sandbox.FileContent;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitResult;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.AttemptOwnerMismatchException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class SubmitServiceTest {

    private static final String ATTEMPT_ID = "attempt-1";
    private static final String STUDENT_ID = "student-1";
    private static final String COMMIT_SHA = "sha-1";
    private static final String BRANCH = ATTEMPT_ID;

    private WorkspaceService workspaceService;
    private AttemptFreezeService attemptFreezeService;
    private AttemptExecutionService attemptExecutionService;
    private PendingDispatchRepository pendingDispatches;
    private EngineCorrectionJpaRepository corrections;
    private SubmitService service;

    @BeforeEach
    void setUp() {
        workspaceService = mock(WorkspaceService.class);
        attemptFreezeService = mock(AttemptFreezeService.class);
        attemptExecutionService = mock(AttemptExecutionService.class);
        pendingDispatches = mock(PendingDispatchRepository.class);
        corrections = mock(EngineCorrectionJpaRepository.class);
        service = new SubmitService(workspaceService, attemptFreezeService, attemptExecutionService,
                pendingDispatches, corrections);
    }

    @Test
    void anAcknowledgedDispatchClearsTheDurableDispatchIntent() {
        Instant frozenAt = Instant.parse("2026-09-17T12:00:00Z");
        when(attemptExecutionService.execute(eq(ATTEMPT_ID), anyList(), eq(frozenAt)))
                .thenReturn(AttemptExecutionResponse.builder().attemptId(ATTEMPT_ID)
                        .status(EngineResultStatus.PARTIAL_PENDING).submissionDatetime(frozenAt).build());
        when(corrections.existsAcknowledgedEvaluation(ATTEMPT_ID)).thenReturn(true);

        service.dispatchFrozen(ATTEMPT_ID, List.of(new WorkspaceFile("Solution.java", "class Solution {}")), frozenAt);

        verify(pendingDispatches).clear(ATTEMPT_ID);
    }

    @Test
    void aPartialCorrectionTheSandboxNeverAcknowledgedKeepsTheDurableDispatchIntent() {
        Instant frozenAt = Instant.parse("2026-09-17T12:00:00Z");
        when(attemptExecutionService.execute(eq(ATTEMPT_ID), anyList(), eq(frozenAt)))
                .thenReturn(AttemptExecutionResponse.builder().attemptId(ATTEMPT_ID)
                        .status(EngineResultStatus.PARTIAL_PENDING).submissionDatetime(frozenAt).build());
        // Asynchronous mode: the PARTIAL correction is stored before the Sandbox is reached, so a
        // correction exists, but without the id of a Sandbox run it is not an acknowledgement.
        when(corrections.findFirstByAttemptIdOrderByCreationDatetimeDesc(ATTEMPT_ID))
                .thenReturn(Optional.of(mock(EngineCorrectionEntity.class)));
        when(corrections.existsAcknowledgedEvaluation(ATTEMPT_ID)).thenReturn(false);

        service.dispatchFrozen(ATTEMPT_ID, List.of(new WorkspaceFile("Solution.java", "class Solution {}")), frozenAt);

        verify(pendingDispatches, never()).clear(any());
    }

    @Test
    void aDispatchTheEngineDidNotAcknowledgeKeepsTheDurableDispatchIntentForTheSweep() {
        Instant frozenAt = Instant.parse("2026-09-17T12:00:00Z");
        when(attemptExecutionService.execute(eq(ATTEMPT_ID), anyList(), eq(frozenAt)))
                .thenReturn(AttemptExecutionResponse.builder().attemptId(ATTEMPT_ID)
                        .status(EngineResultStatus.PARTIAL_PENDING).submissionDatetime(frozenAt).build());

        service.dispatchFrozen(ATTEMPT_ID, List.of(), frozenAt);

        verify(pendingDispatches, never()).clear(any());
    }

    @Test
    void aFailedDispatchKeepsTheDurableDispatchIntentForTheSweep() {
        Instant frozenAt = Instant.parse("2026-09-17T12:00:00Z");
        when(attemptExecutionService.execute(eq(ATTEMPT_ID), anyList(), eq(frozenAt)))
                .thenThrow(new IllegalStateException("engine down"));

        assertThatThrownBy(() -> service.dispatchFrozen(ATTEMPT_ID, List.of(), frozenAt))
                .isInstanceOf(IllegalStateException.class);

        verify(pendingDispatches, never()).clear(any());
    }

    @Test
    void commitsReadsTheFrozenTreeFreezesThenExecutesInOrder() {
        List<WorkspaceFile> files = List.of(new WorkspaceFile("Solution.java", "public class Solution {}"));
        Instant submissionDatetime = Instant.parse("2026-09-17T12:00:00Z");
        when(workspaceService.commitForSubmission(ATTEMPT_ID, STUDENT_ID, files))
                .thenReturn(new CommitResult(COMMIT_SHA, BRANCH, Instant.now()));
        when(attemptFreezeService.freeze(ATTEMPT_ID, COMMIT_SHA)).thenReturn(submissionDatetime);
        when(workspaceService.getFilesForAttempt(ATTEMPT_ID, COMMIT_SHA)).thenReturn(files);
        when(attemptExecutionService.execute(eq(ATTEMPT_ID), anyList(), eq(submissionDatetime)))
                .thenReturn(AttemptExecutionResponse.builder()
                        .attemptId(ATTEMPT_ID)
                        .status(EngineResultStatus.PARTIAL_PENDING)
                        .submissionDatetime(submissionDatetime)
                        .build());

        SubmitResponse response = service.submit(ATTEMPT_ID, STUDENT_ID, files);

        assertThat(response.attemptId()).isEqualTo(ATTEMPT_ID);
        assertThat(response.status()).isEqualTo(EngineResultStatus.PARTIAL_PENDING);
        assertThat(response.commitSha()).isEqualTo(COMMIT_SHA);
        assertThat(response.branch()).isEqualTo(BRANCH);
        assertThat(response.submissionDatetime()).isEqualTo(submissionDatetime);

        InOrder order = inOrder(workspaceService, attemptFreezeService, attemptExecutionService);
        order.verify(workspaceService).commitForSubmission(ATTEMPT_ID, STUDENT_ID, files);
        order.verify(workspaceService).getFilesForAttempt(ATTEMPT_ID, COMMIT_SHA);
        order.verify(attemptFreezeService).freeze(ATTEMPT_ID, COMMIT_SHA);
        order.verify(attemptExecutionService).execute(eq(ATTEMPT_ID), anyList(), eq(submissionDatetime));

        List<FileContent> sentFiles = filesArgument();
        assertThat(sentFiles).hasSize(1);
        assertThat(sentFiles.get(0).getPath()).isEqualTo("Solution.java");
        assertThat(sentFiles.get(0).getContent()).isEqualTo("public class Solution {}");
    }

    @Test
    void executesTheCompleteFrozenTreeInsteadOfTheRequestBody() {
        List<WorkspaceFile> requestFiles = List.of(new WorkspaceFile("Solution.java", "partial save"));
        List<WorkspaceFile> frozenFiles = List.of(
                new WorkspaceFile("Solution.java", "partial save"),
                new WorkspaceFile("Helper.java", "added in an earlier manual save"));
        Instant submissionDatetime = Instant.parse("2026-09-17T12:00:00Z");
        when(workspaceService.commitForSubmission(ATTEMPT_ID, STUDENT_ID, requestFiles))
                .thenReturn(new CommitResult(COMMIT_SHA, BRANCH, Instant.now()));
        when(attemptFreezeService.freeze(ATTEMPT_ID, COMMIT_SHA)).thenReturn(submissionDatetime);
        when(workspaceService.getFilesForAttempt(ATTEMPT_ID, COMMIT_SHA)).thenReturn(frozenFiles);
        when(attemptExecutionService.execute(eq(ATTEMPT_ID), anyList(), eq(submissionDatetime)))
                .thenReturn(AttemptExecutionResponse.builder()
                        .attemptId(ATTEMPT_ID)
                        .status(EngineResultStatus.PARTIAL_PENDING)
                        .submissionDatetime(submissionDatetime)
                        .build());

        service.submit(ATTEMPT_ID, STUDENT_ID, requestFiles);

        List<FileContent> sentFiles = filesArgument();
        assertThat(sentFiles).extracting(FileContent::getPath)
                .containsExactlyInAnyOrder("Solution.java", "Helper.java");
    }

    @Test
    void propagatesOwnerMismatchFromTheCommitAndNeverFreezesOrExecutes() {
        List<WorkspaceFile> files = List.of(new WorkspaceFile("Solution.java", "code"));
        when(workspaceService.commitForSubmission(ATTEMPT_ID, STUDENT_ID, files))
                .thenThrow(new AttemptOwnerMismatchException("not the owner"));

        assertThatThrownBy(() -> service.submit(ATTEMPT_ID, STUDENT_ID, files))
                .isInstanceOf(AttemptOwnerMismatchException.class);

        verifyNoInteractions(attemptFreezeService, attemptExecutionService);
    }

    @Test
    void propagatesAConflictFromTheCommitAndNeverFreezesOrExecutes() {
        List<WorkspaceFile> files = List.of(new WorkspaceFile("Solution.java", "code"));
        when(workspaceService.commitForSubmission(ATTEMPT_ID, STUDENT_ID, files))
                .thenThrow(new RepositoryConflictException("already submitted"));

        assertThatThrownBy(() -> service.submit(ATTEMPT_ID, STUDENT_ID, files))
                .isInstanceOf(RepositoryConflictException.class);

        verifyNoInteractions(attemptFreezeService, attemptExecutionService);
    }

    @Test
    void translatesALostFreezeRaceIntoAConflictAndNeverExecutes() {
        List<WorkspaceFile> files = List.of(new WorkspaceFile("Solution.java", "code"));
        when(workspaceService.commitForSubmission(ATTEMPT_ID, STUDENT_ID, files))
                .thenReturn(new CommitResult(COMMIT_SHA, BRANCH, Instant.now()));
        when(workspaceService.getFilesForAttempt(ATTEMPT_ID, COMMIT_SHA)).thenReturn(files);
        when(attemptFreezeService.freeze(ATTEMPT_ID, COMMIT_SHA))
                .thenThrow(new AttemptAlreadyExecutedException(ATTEMPT_ID));

        assertThatThrownBy(() -> service.submit(ATTEMPT_ID, STUDENT_ID, files))
                .isInstanceOf(RepositoryConflictException.class);

        verify(attemptExecutionService, never()).execute(any(), any(), any());
    }

    @Test
    void propagatesAFrozenTreeReadFailureAndNeverFreezesOrExecutes() {
        // Reading the frozen commit happens before freeze() precisely so a transient failure here
        // (e.g. GitHub retries exhausted by WorkspaceRetryPolicy) leaves the attempt IN_PROGRESS
        // instead of stranding it as SUBMITTED with nothing ever sent to evaluation.
        List<WorkspaceFile> files = List.of(new WorkspaceFile("Solution.java", "code"));
        when(workspaceService.commitForSubmission(ATTEMPT_ID, STUDENT_ID, files))
                .thenReturn(new CommitResult(COMMIT_SHA, BRANCH, Instant.now()));
        when(workspaceService.getFilesForAttempt(ATTEMPT_ID, COMMIT_SHA))
                .thenThrow(new ProviderTransientException("GitHub read retries exhausted"));

        assertThatThrownBy(() -> service.submit(ATTEMPT_ID, STUDENT_ID, files))
                .isInstanceOf(ProviderTransientException.class);

        verify(attemptFreezeService, never()).freeze(any(), any());
        verifyNoInteractions(attemptExecutionService);
    }

    @Test
    void rejectsAnUnexpectedlyEmptyFrozenTreeAndNeverFreezesOrExecutes() {
        List<WorkspaceFile> files = List.of(new WorkspaceFile("Solution.java", "code"));
        when(workspaceService.commitForSubmission(ATTEMPT_ID, STUDENT_ID, files))
                .thenReturn(new CommitResult(COMMIT_SHA, BRANCH, Instant.now()));
        when(workspaceService.getFilesForAttempt(ATTEMPT_ID, COMMIT_SHA)).thenReturn(List.of());

        assertThatThrownBy(() -> service.submit(ATTEMPT_ID, STUDENT_ID, files))
                .isInstanceOf(ProviderTransientException.class);

        verify(attemptFreezeService, never()).freeze(any(), any());
        verifyNoInteractions(attemptExecutionService);
    }

    @Test
    void freezeDeliveryDelegatesToTheSharedFreezeAndSurfacesALostRace() {
        Instant frozenAt = Instant.parse("2026-09-17T12:00:00Z");
        when(attemptFreezeService.freeze(ATTEMPT_ID, COMMIT_SHA)).thenReturn(frozenAt);

        assertThat(service.freezeDelivery(ATTEMPT_ID, COMMIT_SHA)).isEqualTo(frozenAt);

        when(attemptFreezeService.freeze(ATTEMPT_ID, "sha-2"))
                .thenThrow(new AttemptAlreadyExecutedException(ATTEMPT_ID));
        assertThatThrownBy(() -> service.freezeDelivery(ATTEMPT_ID, "sha-2"))
                .isInstanceOf(AttemptAlreadyExecutedException.class);
        verifyNoInteractions(attemptExecutionService);
    }

    @Test
    void dispatchFrozenMapsTheTreeToSandboxFilesAndExecutes() {
        Instant frozenAt = Instant.parse("2026-09-17T12:00:00Z");
        AttemptExecutionResponse outcome = AttemptExecutionResponse.builder().attemptId(ATTEMPT_ID)
                .status(EngineResultStatus.PARTIAL_PENDING).submissionDatetime(frozenAt).build();
        when(attemptExecutionService.execute(eq(ATTEMPT_ID), anyList(), eq(frozenAt))).thenReturn(outcome);

        AttemptExecutionResponse result = service.dispatchFrozen(ATTEMPT_ID,
                List.of(new WorkspaceFile("src/A.java", "class A {}")), frozenAt);

        assertThat(result).isSameAs(outcome);
        assertThat(filesArgument()).extracting(FileContent::getPath, FileContent::getContent)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("src/A.java", "class A {}"));
        verifyNoInteractions(workspaceService, attemptFreezeService);
    }

    @SuppressWarnings("unchecked")
    private List<FileContent> filesArgument() {
        org.mockito.ArgumentCaptor<List<FileContent>> captor = org.mockito.ArgumentCaptor.forClass(List.class);
        verify(attemptExecutionService).execute(eq(ATTEMPT_ID), captor.capture(), any());
        return captor.getValue();
    }
}
