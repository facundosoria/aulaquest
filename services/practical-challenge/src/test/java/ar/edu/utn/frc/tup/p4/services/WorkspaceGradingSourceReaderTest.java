package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.workspace.application.AttemptSubmissionQueryService;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class WorkspaceGradingSourceReaderTest {

    private static final String ATTEMPT = "attempt-1";
    private static final String SHA = "a".repeat(40);

    private final AttemptSubmissionQueryService submissions = mock(AttemptSubmissionQueryService.class);
    private final WorkspaceGradingSourceReader reader = new WorkspaceGradingSourceReader(submissions);

    @Test
    void mapsOnlyTheBoundedFilesOfTheRequestedFrozenCommit() {
        when(submissions.filesForEvaluation(ATTEMPT)).thenReturn(new AttemptSubmissionQueryService.Files(
                ATTEMPT, SHA, List.of(new WorkspaceFile("src/Main.java", "class Main {}"))));

        var files = reader.read(ATTEMPT, SHA);

        assertThat(files).hasSize(1);
        assertThat(files.getFirst().getPath()).isEqualTo("src/Main.java");
        assertThat(files.getFirst().getContent()).isEqualTo("class Main {}");
    }

    @Test
    void refusesWhenTheReaderResolvesAnotherCommit() {
        when(submissions.filesForEvaluation(ATTEMPT)).thenReturn(new AttemptSubmissionQueryService.Files(
                ATTEMPT, "b".repeat(40), List.of()));

        assertThatThrownBy(() -> reader.read(ATTEMPT, SHA)).isInstanceOf(IllegalStateException.class);
    }
}
