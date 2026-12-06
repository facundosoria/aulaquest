package ar.edu.utn.frc.tup.p4.bugfix.infrastructure;

import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewRun;
import ar.edu.utn.frc.tup.p4.bugfix.domain.PreviewTestSource;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.workspace.application.port.CourseGitConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitResult;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceRepository;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitProviderFactory;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BugFixPreviewSnapshotStoreTest {

    @Test
    void publishesTheDraftAsAProjectCommitAndAPrivateTestsCommit() {
        CourseGitConfigPort configs = mock(CourseGitConfigPort.class);
        GitProviderFactory providers = mock(GitProviderFactory.class);
        GitProviderPort provider = mock(GitProviderPort.class);
        GitCourseConfig config = new GitCourseConfig(GitProviderType.GITHUB, "org", null);
        when(configs.findByCohortId("cohort-1")).thenReturn(Optional.of(config));
        when(providers.getProvider(GitProviderType.GITHUB)).thenReturn(provider);
        when(provider.getOrCreatePlatformRepository(config, "regrades")).thenReturn(
                new WorkspaceRepository("repo-1", "https://github.com/org/regrades", "main", "head"));
        when(provider.commitToPlatformRepository(eq(config), eq("repo-1"), any(), any(), any()))
                .thenReturn(new CommitResult("project-sha", "b", Instant.now()))
                .thenReturn(new CommitResult("tests-sha", "b", Instant.now()));
        BugFixPreviewRun run = BugFixPreviewRun.builder().previewId("preview-1").courseId("course-1")
                .courseCohortId("cohort-1")
                .language(ProgrammingLanguage.JAVA).testSource(PreviewTestSource.DRAFT)
                .files(List.of(new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}"),
                        new WorkspaceFile("src/test/java/ar/edu/utn/visible/VisibleTest.java", "class VisibleTest {}"),
                        new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java",
                                "class HiddenTest {}"),
                        new WorkspaceFile("tests/grading.yml", "version: 1"))).build();

        var published = new BugFixPreviewSnapshotStore(configs, providers, "regrades").publishDraft(run);

        verify(configs).findByCohortId("cohort-1");
        verify(configs, never()).findByCourseId(any());
        assertThat(published.source().commitSha()).isEqualTo("project-sha");
        assertThat(published.tests().commitSha()).isEqualTo("tests-sha");
        assertThat(published.tests().repository()).isEqualTo("org/regrades");
        var branches = ArgumentCaptor.forClass(String.class);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<WorkspaceFile>> files = ArgumentCaptor.forClass(List.class);
        verify(provider, times(2)).commitToPlatformRepository(eq(config), eq("repo-1"), branches.capture(),
                files.capture(), any());
        assertThat(branches.getAllValues()).containsExactly("bug-fix-preview-preview-1",
                "bug-fix-preview-preview-1-tests");
        assertThat(files.getAllValues().get(0)).extracting(WorkspaceFile::path).containsExactly(
                "src/main/java/ar/edu/utn/Main.java", "src/test/java/ar/edu/utn/visible/VisibleTest.java");
        assertThat(files.getAllValues().get(1)).extracting(WorkspaceFile::path).containsExactly(
                "tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "tests/grading.yml");
    }
}
