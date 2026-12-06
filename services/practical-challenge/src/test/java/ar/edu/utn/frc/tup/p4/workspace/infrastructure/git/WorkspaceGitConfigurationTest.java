package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git;

import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github.GitHubInstallationTokenProvider;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github.GitHubProviderAdapter;

import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkspaceGitConfigurationTest {

    private final WorkspaceGitConfiguration configuration = new WorkspaceGitConfiguration();

    @Test
    void selectsTheEnvironmentStoreByDefault() {
        assertThat(configuration.secretStore(propertiesWith("env"))).isInstanceOf(EnvSecretStore.class);
    }

    @Test
    void selectsTheFileStore() {
        assertThat(configuration.secretStore(propertiesWith("file"))).isInstanceOf(FileSecretStore.class);
    }

    @Test
    void selectsTheVaultStore() {
        assertThat(configuration.secretStore(propertiesWith("vault"))).isInstanceOf(VaultSecretStore.class);
    }

    @Test
    void fallsBackToTheEnvironmentStoreWhenTheFlavourIsMissing() {
        assertThat(configuration.secretStore(propertiesWith(null))).isInstanceOf(EnvSecretStore.class);
    }

    @Test
    void buildsTheGithubBeansWithoutReadingTheConfiguration() {
        WorkspaceGitProperties properties = new WorkspaceGitProperties();
        GitCredentialResolver resolver = configuration.gitCredentialResolver(configuration.secretStore(properties));

        GitHubInstallationTokenProvider tokenProvider =
                configuration.gitHubInstallationTokenProvider(RestClient.builder(), properties, resolver);
        GitProviderPort adapter = configuration.gitHubProviderAdapter(RestClient.builder(), properties, tokenProvider,
                ar.edu.utn.frc.tup.p4.workspace.observability.ProvisioningTimings.logOnly());

        assertThat(tokenProvider).isNotNull();
        assertThat(adapter).isInstanceOf(GitHubProviderAdapter.class);
    }

    @Test
    void anUnconfiguredAdapterFailsAtCallTimeInsteadOfAtStartup() {
        WorkspaceGitProperties properties = new WorkspaceGitProperties();
        GitCredentialResolver resolver = configuration.gitCredentialResolver(configuration.secretStore(properties));
        GitHubInstallationTokenProvider tokenProvider =
                configuration.gitHubInstallationTokenProvider(RestClient.builder(), properties, resolver);
        GitProviderPort adapter = configuration.gitHubProviderAdapter(RestClient.builder(), properties, tokenProvider,
                ar.edu.utn.frc.tup.p4.workspace.observability.ProvisioningTimings.logOnly());

        assertThatThrownBy(() -> adapter.getOrCreateStudentRepository(null, null))
                .isInstanceOf(WorkspaceNotConfiguredException.class);
    }

    @Test
    void anUnconfiguredAdapterFailsThePreFlightCheckAsNotConfigured() {
        WorkspaceGitProperties properties = new WorkspaceGitProperties();
        GitCredentialResolver resolver = configuration.gitCredentialResolver(configuration.secretStore(properties));
        GitHubInstallationTokenProvider tokenProvider =
                configuration.gitHubInstallationTokenProvider(RestClient.builder(), properties, resolver);
        GitProviderPort adapter = configuration.gitHubProviderAdapter(RestClient.builder(), properties, tokenProvider,
                ar.edu.utn.frc.tup.p4.workspace.observability.ProvisioningTimings.logOnly());

        assertThatThrownBy(() -> adapter.checkStatus(null))
                .isInstanceOf(WorkspaceNotConfiguredException.class);
    }

    private WorkspaceGitProperties propertiesWith(String flavour) {
        WorkspaceGitProperties properties = new WorkspaceGitProperties();
        properties.setSecretStore(flavour);
        return properties;
    }
}
