package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git;

import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class VaultSecretStoreTest {

    @Test
    void raisesNotConfiguredForEveryRead() {
        VaultSecretStore store = new VaultSecretStore();

        assertThatThrownBy(() -> store.read("vault:secret/github"))
                .isInstanceOf(WorkspaceNotConfiguredException.class)
                .hasMessageContaining("vault")
                .hasMessageContaining("not implemented");
    }
}
