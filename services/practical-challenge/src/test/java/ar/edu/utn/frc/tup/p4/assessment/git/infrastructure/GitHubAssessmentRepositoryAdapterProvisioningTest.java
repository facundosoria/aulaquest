package ar.edu.utn.frc.tup.p4.assessment.git.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitProxyException;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitProxyFailure;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.port.CourseGitConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github.GitHubInstallationTokenProvider;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * The proxy answers the phase of the workspace before it ever tries to mint a
 * credential: PROVISIONING retries, FAILED does not, and a READY attempt
 * without a repository keeps the not-configured answer of always.
 */
class GitHubAssessmentRepositoryAdapterProvisioningTest {

    private final AttemptJpaRepository attempts = mock(AttemptJpaRepository.class);
    private final CourseGitConfigPort courseGitConfig = mock(CourseGitConfigPort.class);
    private final GitHubInstallationTokenProvider tokens = mock(GitHubInstallationTokenProvider.class);

    private final GitHubAssessmentRepositoryAdapter adapter = new GitHubAssessmentRepositoryAdapter(attempts,
            mock(ar.edu.utn.frc.tup.p4.repositories.AttemptTemplateBindingJpaRepository.class),
            courseGitConfig, tokens, mock(AssessmentGitProperties.class));

    @Test
    void answersARetryableProvisioningRefusalForAWorkspaceBeingPrepared() {
        when(attempts.findById("attempt-1")).thenReturn(Optional.of(attempt(ProvisioningStatus.PROVISIONING)));

        assertThatThrownBy(() -> adapter.resolve("attempt-1"))
                .isInstanceOfSatisfying(GitProxyException.class,
                        failure -> assertThat(failure.failure()).isEqualTo(GitProxyFailure.WORKSPACE_PROVISIONING));
        verifyNoInteractions(tokens);
    }

    @Test
    void answersAFailedWorkspaceRefusalForAFailedProvisioning() {
        when(attempts.findById("attempt-1")).thenReturn(Optional.of(attempt(ProvisioningStatus.FAILED)));

        assertThatThrownBy(() -> adapter.resolve("attempt-1"))
                .isInstanceOfSatisfying(GitProxyException.class,
                        failure -> assertThat(failure.failure()).isEqualTo(GitProxyFailure.WORKSPACE_FAILED));
        verifyNoInteractions(tokens);
    }

    @Test
    void aReadyAttemptWithoutARepositoryKeepsTheNotConfiguredAnswerOfAlways() {
        when(attempts.findById("attempt-1")).thenReturn(Optional.of(attempt(ProvisioningStatus.READY)));

        assertThatThrownBy(() -> adapter.resolve("attempt-1"))
                .isInstanceOfSatisfying(GitProxyException.class,
                        failure -> assertThat(failure.failure()).isEqualTo(GitProxyFailure.NOT_CONFIGURED));
    }

    private static AttemptEntity attempt(ProvisioningStatus status) {
        return AttemptEntity.builder().id("attempt-1").studentId("student-1").provisioningStatus(status).build();
    }
}
