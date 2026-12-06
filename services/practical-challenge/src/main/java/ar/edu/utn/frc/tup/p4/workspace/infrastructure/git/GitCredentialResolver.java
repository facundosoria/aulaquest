package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git;

import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderAuthException;

/**
 * Resolves the credential material a provider adapter needs while keeping the
 * secret out of the rest of the system. It is a plain class with a constructor
 * and no Spring annotations so it is trivial to build in tests; the secret is
 * never logged and never included in an exception message.
 */
public class GitCredentialResolver {

    /**
     * Store used to read the secret material.
     */
    private final SecretStore secretStore;

    /**
     * Creates the resolver on top of a secret store.
     * @param store the store used to read the secret material
     */
    public GitCredentialResolver(SecretStore store) {
        this.secretStore = store;
    }

    /**
     * Resolves the credential material referenced for a provider.
     * @param credentialReference the store reference of the credential
     * @param providerType the provider that will use the credential
     * @return the resolved secret material
     * @throws ProviderAuthException when the reference cannot be resolved
     */
    public String resolve(String credentialReference, GitProviderType providerType) {
        if (credentialReference == null || credentialReference.isBlank()) {
            throw new ProviderAuthException(
                    "No credential reference is configured for provider " + providerType);
        }
        return secretStore.read(credentialReference)
                .filter(value -> !value.isBlank())
                .orElseThrow(() -> new ProviderAuthException(
                        "The credential reference could not be resolved for provider " + providerType));
    }
}
