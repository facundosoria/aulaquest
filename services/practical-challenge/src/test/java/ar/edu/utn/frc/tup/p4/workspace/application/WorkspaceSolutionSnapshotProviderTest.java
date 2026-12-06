package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class WorkspaceSolutionSnapshotProviderTest {

    private static final String ATTEMPT_ID = "attempt-1";

    private static final String SUBMITTED_SHA = "0123456789abcdef0123456789abcdef01234567";

    private AttemptJpaRepository attemptRepository;

    private WorkspaceService workspaceService;

    private WorkspaceSolutionSnapshotProvider provider;

    @BeforeEach
    void setUp() {
        attemptRepository = mock(AttemptJpaRepository.class);
        workspaceService = mock(WorkspaceService.class);
        provider = new WorkspaceSolutionSnapshotProvider(attemptRepository, workspaceService);
    }

    @Test
    void readsTheFilesOfTheDeliveredCommit() {
        AttemptEntity attempt = anAttemptSubmittedAt(SUBMITTED_SHA);
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(workspaceService.getFilesForAttempt(ATTEMPT_ID, SUBMITTED_SHA)).thenReturn(
                List.of(new WorkspaceFile("Main.java", "class Main {}")));

        Optional<List<SourceFile>> files = provider.findFiles(ATTEMPT_ID);

        assertThat(files).isPresent();
        assertThat(files.get()).extracting(SourceFile::getPath).containsExactly("Main.java");
        assertThat(files.get()).extracting(SourceFile::getContent).containsExactly("class Main {}");
    }

    @Test
    void answersEmptyWhenTheAttemptHasNoDeliveredCommitYet() {
        AttemptEntity attempt = anAttemptSubmittedAt(null);
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));

        Optional<List<SourceFile>> files = provider.findFiles(ATTEMPT_ID);

        assertThat(files).isEmpty();
    }

    @Test
    void answersEmptyWhenTheAttemptDoesNotExist() {
        when(attemptRepository.findById("missing")).thenReturn(Optional.empty());

        Optional<List<SourceFile>> files = provider.findFiles("missing");

        assertThat(files).isEmpty();
    }

    @Test
    void answersEmptyWhenTheReadFails() {
        AttemptEntity attempt = anAttemptSubmittedAt(SUBMITTED_SHA);
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(workspaceService.getFilesForAttempt(any(), any()))
                .thenThrow(new WorkspaceNotConfiguredException("provider unreachable"));

        Optional<List<SourceFile>> files = provider.findFiles(ATTEMPT_ID);

        assertThat(files).isEmpty();
    }

    private AttemptEntity anAttemptSubmittedAt(String submittedSha) {
        AttemptEntity attempt = AttemptEntity.builder()
                .id(ATTEMPT_ID)
                .practicalChallenge(PracticalChallengeEntity.builder().id("challenge-1").build())
                .repositoryUrl("https://git.test/org/student-repository")
                .creationDatetime(Instant.now())
                .studentId("student-1")
                .build();
        if (submittedSha != null) {
            attempt.recordSubmission(submittedSha);
        }
        return attempt;
    }
}
