package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.dtos.AttemptSubmissionResponse;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.ResolvedGitRef;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitProviderFactory;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AttemptSubmissionChangeServiceTest {

    private static final String ATTEMPT = "attempt";

    private static final String BASE = "b".repeat(40);

    private static final String SUBMITTED = "a".repeat(40);

    private static final String TREE = "c".repeat(40);

    private final AttemptSubmissionContextQuery query = mock(AttemptSubmissionContextQuery.class);

    private final GitProviderPort provider = mock(GitProviderPort.class);

    private final GitProviderFactory factory = mock(GitProviderFactory.class);

    private final GitCourseConfig config = new GitCourseConfig(GitProviderType.GITHUB, "org", "https://git.test");

    private AttemptSubmissionChangeService service() {
        WorkspaceGitProperties properties = new WorkspaceGitProperties();
        properties.setMaxRetries(0);
        return new AttemptSubmissionChangeService(query, factory, new WorkspaceRetryPolicy(properties));
    }

    private void context(String submittedSha, String baseSha, GitCourseConfig courseConfig) {
        var metadata = new AttemptSubmissionResponse(ATTEMPT, "challenge", submittedSha, Instant.EPOCH,
                Instant.EPOCH.plusSeconds(30), 30_000L, true, "challenge");
        when(query.readForEvaluation(ATTEMPT)).thenReturn(
                new AttemptSubmissionContextQuery.Context(metadata, "org/repo", courseConfig, baseSha));
        when(factory.getProvider(GitProviderType.GITHUB)).thenReturn(provider);
    }

    @Test
    void theSameCommitIsUnchangedWithoutReadingGit() {
        context(BASE, BASE, config);

        assertThat(service().findUnchanged(ATTEMPT)).contains(true);
        verifyNoInteractions(provider);
    }

    @Test
    void anEmptyCommitHasANewIdAndTheSameTreeSoItIsUnchanged() {
        context(SUBMITTED, BASE, config);
        when(provider.resolveRef(config, "org/repo", BASE)).thenReturn(new ResolvedGitRef(BASE, TREE));
        when(provider.resolveRef(config, "org/repo", SUBMITTED)).thenReturn(new ResolvedGitRef(SUBMITTED, TREE));

        assertThat(service().findUnchanged(ATTEMPT)).contains(true);
    }

    @Test
    void aDifferentTreeIsChanged() {
        context(SUBMITTED, BASE, config);
        when(provider.resolveRef(config, "org/repo", BASE)).thenReturn(new ResolvedGitRef(BASE, TREE));
        when(provider.resolveRef(config, "org/repo", SUBMITTED))
                .thenReturn(new ResolvedGitRef(SUBMITTED, "d".repeat(40)));

        assertThat(service().findUnchanged(ATTEMPT)).contains(false);
    }

    @Test
    void anUnprovableSubmissionIsEmptyAndNeverUnchanged() {
        context(SUBMITTED, null, config);
        assertThat(service().findUnchanged(ATTEMPT)).isEmpty();

        context("not-a-sha", BASE, config);
        assertThat(service().findUnchanged(ATTEMPT)).isEmpty();

        context(SUBMITTED, BASE, null);
        assertThat(service().findUnchanged(ATTEMPT)).isEmpty();
    }

    @Test
    void aProviderFailureFailsOpen() {
        context(SUBMITTED, BASE, config);
        when(provider.resolveRef(config, "org/repo", BASE)).thenThrow(new RepositoryConflictException("down"));

        assertThat(service().findUnchanged(ATTEMPT)).isEqualTo(Optional.empty());
    }

    @Test
    void anAttemptThatCannotBeLoadedFailsOpen() {
        when(query.readForEvaluation(ATTEMPT)).thenThrow(
                new ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException(ATTEMPT));

        assertThat(service().findUnchanged(ATTEMPT)).isEmpty();
    }
}
