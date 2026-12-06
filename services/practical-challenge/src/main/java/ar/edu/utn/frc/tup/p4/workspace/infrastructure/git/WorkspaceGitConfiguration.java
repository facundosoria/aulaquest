package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git;

import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github.GitHubInstallationTokenProvider;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github.GitHubProviderAdapter;
import ar.edu.utn.frc.tup.p4.workspace.observability.ProvisioningTimings;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

import java.util.Locale;

/**
 * Wires the collaborators of the Git workspace module: the selected
 * {@link SecretStore}, the shared {@link GitCredentialResolver} and the
 * GitHub provider beans. No bean reads a secret or reaches the network at
 * build time, so an unconfigured application starts and fails at call time.
 */
@Configuration
public class WorkspaceGitConfiguration {

    /**
     * Value of {@code app.git.secret-store} that selects the file store.
     */
    private static final String SECRET_STORE_FILE = "file";

    /**
     * Value of {@code app.git.secret-store} that selects the vault store.
     */
    private static final String SECRET_STORE_VAULT = "vault";

    /**
     * Selects the secret store implementation declared by the module
     * configuration. Any value other than {@code file} or {@code vault},
     * including an absent one, falls back to the environment store, so the
     * selection never fails at startup.
     * @param properties the module properties that carry the selected store
     * @return the selected secret store
     */
    @Bean
    public SecretStore secretStore(WorkspaceGitProperties properties) {
        String flavour = properties.getSecretStore();
        if (flavour == null) {
            return new EnvSecretStore();
        }
        return switch (flavour.trim().toLowerCase(Locale.ROOT)) {
            case SECRET_STORE_FILE -> new FileSecretStore();
            case SECRET_STORE_VAULT -> new VaultSecretStore();
            default -> new EnvSecretStore();
        };
    }

    /**
     * Creates the credential resolver shared by the provider adapters.
     * @param secretStore the selected secret store
     * @return the credential resolver
     */
    @Bean
    public GitCredentialResolver gitCredentialResolver(SecretStore secretStore) {
        return new GitCredentialResolver(secretStore);
    }

    /**
     * Registers the GitHub installation token provider.
     * @param clientBuilder the REST client builder of the application context
     * @param properties the module properties
     * @param credentialResolver the resolver of the app private key
     * @return the GitHub installation token provider
     */
    @Bean
    public GitHubInstallationTokenProvider gitHubInstallationTokenProvider(
            RestClient.Builder clientBuilder, WorkspaceGitProperties properties,
            GitCredentialResolver credentialResolver) {
        return new GitHubInstallationTokenProvider(clientBuilder, properties, credentialResolver);
    }

    /**
     * Registers the GitHub provider adapter on the shared token provider.
     * @param clientBuilder the REST client builder of the application context
     * @param properties the module properties
     * @param tokenProvider the shared installation token provider
     * @param timings the timings of provider calls and provisioning phases
     * @return the GitHub provider adapter
     */
    @Bean
    public GitProviderPort gitHubProviderAdapter(
            RestClient.Builder clientBuilder, WorkspaceGitProperties properties,
            GitHubInstallationTokenProvider tokenProvider, ProvisioningTimings timings) {
        return new GitHubProviderAdapter(clientBuilder, properties, tokenProvider, timings);
    }
}
