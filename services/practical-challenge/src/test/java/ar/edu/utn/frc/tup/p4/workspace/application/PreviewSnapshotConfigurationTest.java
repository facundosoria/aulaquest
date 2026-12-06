package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewRun;
import ar.edu.utn.frc.tup.p4.bugfix.infrastructure.BugFixPreviewSnapshotStore;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringPreviewRun;
import ar.edu.utn.frc.tup.p4.refactoring.infrastructure.RefactoringPreviewSnapshotStore;
import ar.edu.utn.frc.tup.p4.workspace.application.port.CourseGitConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitProviderFactory;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class PreviewSnapshotConfigurationTest {
    @Test
    void bothStoresPreserveConfigurationFailuresAsInternalCauses() {
        var configs = mock(CourseGitConfigPort.class);
        var providers = mock(GitProviderFactory.class);
        var failure = new IllegalStateException("internal configuration failure");
        when(configs.findByCohortId("cohort-1")).thenThrow(failure);
        var bugFix = new BugFixPreviewSnapshotStore(configs, providers, "regrades");
        var refactoring = new RefactoringPreviewSnapshotStore(configs, providers, "regrades");
        assertThatThrownBy(() -> bugFix.publish(BugFixPreviewRun.builder().courseCohortId("cohort-1").build()))
                .isInstanceOf(WorkspaceNotConfiguredException.class).hasCause(failure);
        assertThatThrownBy(() -> refactoring.publish(RefactoringPreviewRun.builder().courseCohortId("cohort-1").build()))
                .isInstanceOf(WorkspaceNotConfiguredException.class).hasCause(failure);
        verifyNoInteractions(providers);
    }
}
