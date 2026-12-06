package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git;

import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;

import java.util.Optional;

/**
 * Skeleton for a HashiCorp Vault backed secret store. Pending: the vault
 * integration is not implemented yet, so every read fails fast with a
 * {@link WorkspaceNotConfiguredException}.
 */
@SuppressWarnings("PMD.AtLeastOneConstructor")
public class VaultSecretStore implements SecretStore {

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<String> read(String reference) {
        throw new WorkspaceNotConfiguredException(
                "The vault secret store integration is not implemented yet");
    }
}
