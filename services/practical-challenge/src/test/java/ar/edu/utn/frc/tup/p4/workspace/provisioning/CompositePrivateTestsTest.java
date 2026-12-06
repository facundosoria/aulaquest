package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CompositePrivateTestsTest {

    private final WorkspaceService workspaceService = mock(WorkspaceService.class);
    private final GitProviderPort provider = mock(GitProviderPort.class);
    private final GitCourseConfig config = mock(GitCourseConfig.class);
    private final PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().id("c-1").build();

    @Test
    void namesTheRepositoryAndOnlyThePrivateMissingFiles() {
        when(workspaceService.missingContentOf(any(), any(), any()))
                .thenReturn(List.of("tests/grading.yml", "tests/hidden/HiddenTests.csproj", "src/Main.cs"));

        assertThatThrownBy(() -> CompositePrivateTests.require(workspaceService, provider, config, challenge,
                "org/repo", "main-sha", "tests-sha"))
                .isInstanceOf(WorkspaceNotConfiguredException.class)
                .hasMessageContaining("org/repo").hasMessageContaining("tests/grading.yml")
                .hasMessageContaining("tests/hidden/HiddenTests.csproj").hasMessageNotContaining("src/Main.cs");
    }

    @Test
    void passesWhenNoPrivateFileIsMissing() {
        when(workspaceService.missingContentOf(any(), any(), any())).thenReturn(List.of("src/Main.cs"));

        assertThatCode(() -> CompositePrivateTests.require(workspaceService, provider, config, challenge,
                "org/repo", "main-sha", "tests-sha")).doesNotThrowAnyException();
    }
}
