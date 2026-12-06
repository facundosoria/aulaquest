package ar.edu.utn.frc.tup.p4.composition.infrastructure;

import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.port.OrganizationGitRepositoryConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.OrganizationGitRepositoryConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitProviderFactory;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class GitDeclaredComponentsReaderTest {

    private static final String SHA = "a".repeat(40);

    private static final String EVALUATION = "{\"composition_version\":2,\"selected_components\":[\"api\"],"
            + "\"components\":[{\"component_id\":\"api\",\"hidden_tests\":[]}]}";

    private final PracticalChallengeJpaRepository challenges = mock(PracticalChallengeJpaRepository.class);

    private final GitProviderPort provider = mock(GitProviderPort.class);

    private GitDeclaredComponentsReader reader;

    @BeforeEach
    void setUp() {
        OrganizationGitRepositoryConfigPort configs = mock(OrganizationGitRepositoryConfigPort.class);
        GitProviderFactory providers = mock(GitProviderFactory.class);
        UUID organization = UUID.fromString("00000000-0000-0000-0000-000000000009");
        when(challenges.findById("challenge-1")).thenReturn(Optional.of(PracticalChallengeEntity.builder()
                .id("challenge-1").organizationId(organization)
                .repositoryUrl("https://github.com/org/challenge").build()));
        when(configs.resolve(organization)).thenReturn(new OrganizationGitRepositoryConfig(GitProviderType.GITHUB,
                "org", URI.create("https://api.github.com"), 7L));
        when(providers.getProvider(GitProviderType.GITHUB)).thenReturn(provider);
        reader = new GitDeclaredComponentsReader(challenges, configs, providers);
    }

    @Test
    void readsTheDeclaredComponentsOfTheEvaluationAtTheCommit() {
        when(provider.getRepositoryFiles(any(GitCourseConfig.class), eq("https://github.com/org/challenge"),
                eq(SHA))).thenReturn(List.of(new WorkspaceFile("tests/composition-evaluation.json", EVALUATION)));

        assertThat(reader.declaredAt("challenge-1", SHA)).contains(List.of("api"));
    }

    @Test
    void aCommitWithoutAnEvaluationDeclaresNothingKnown() {
        when(provider.getRepositoryFiles(any(GitCourseConfig.class), any(), eq(SHA)))
                .thenReturn(List.of(new WorkspaceFile("tests/grading.yml", "schema: 1")));

        assertThat(reader.declaredAt("challenge-1", SHA)).isEmpty();
    }

    @Test
    void anImmutableCommitIsReadOnlyOnce() {
        when(provider.getRepositoryFiles(any(GitCourseConfig.class), any(), eq(SHA)))
                .thenReturn(List.of(new WorkspaceFile("tests/composition-evaluation.json", EVALUATION)));

        reader.declaredAt("challenge-1", SHA);
        reader.declaredAt("challenge-1", SHA);

        verify(provider, times(1)).getRepositoryFiles(any(GitCourseConfig.class), any(), eq(SHA));
    }

    @Test
    void aFailedReadIsNotRememberedAndReachesTheCaller() {
        when(provider.getRepositoryFiles(any(GitCourseConfig.class), any(), eq(SHA)))
                .thenThrow(new IllegalStateException("provider down"))
                .thenReturn(List.of(new WorkspaceFile("tests/composition-evaluation.json", EVALUATION)));

        assertThatThrownBy(() -> reader.declaredAt("challenge-1", SHA)).isInstanceOf(IllegalStateException.class);
        assertThat(reader.declaredAt("challenge-1", SHA)).contains(List.of("api"));
    }

    @Test
    void anUnknownChallengeOrAMissingCommitIsNeverReadFromGit() {
        when(challenges.findById("missing")).thenReturn(Optional.empty());

        assertThat(reader.declaredAt("missing", SHA)).isEmpty();
        assertThat(reader.declaredAt(null, SHA)).isEmpty();
        assertThat(reader.declaredAt("challenge-1", null)).isEmpty();
        assertThat(reader.declaredAt("challenge-1", " ")).isEmpty();
        verifyNoInteractions(provider);
        verify(challenges, never()).findById(null);
    }
}
