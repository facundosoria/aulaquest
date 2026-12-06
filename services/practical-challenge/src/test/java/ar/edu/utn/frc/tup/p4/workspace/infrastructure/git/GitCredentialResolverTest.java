package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git;

import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderAuthException;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GitCredentialResolverTest {

    @Test
    void delegatesToSecretStore() {
        SecretStore secretStore = mock(SecretStore.class);
        when(secretStore.read("env:GIT_TOKEN")).thenReturn(Optional.of("resolved-secret"));
        GitCredentialResolver resolver = new GitCredentialResolver(secretStore);

        String secret = resolver.resolve("env:GIT_TOKEN", GitProviderType.GITHUB);

        assertThat(secret).isEqualTo("resolved-secret");
        verify(secretStore).read("env:GIT_TOKEN");
    }

    @Test
    void doesNotLeakSecretWhenReferenceUnknown() {
        SecretStore secretStore = mock(SecretStore.class);
        when(secretStore.read("inline:super-secret")).thenReturn(Optional.empty());
        GitCredentialResolver resolver = new GitCredentialResolver(secretStore);

        assertThatThrownBy(() -> resolver.resolve("inline:super-secret", GitProviderType.GITHUB))
                .isInstanceOf(ProviderAuthException.class)
                .hasMessageNotContaining("super-secret")
                .hasMessageContaining("GITHUB");
    }

    @Test
    void raisesAuthWhenReferenceIsBlank() {
        GitCredentialResolver resolver = new GitCredentialResolver(mock(SecretStore.class));

        assertThatThrownBy(() -> resolver.resolve("  ", GitProviderType.GITHUB))
                .isInstanceOf(ProviderAuthException.class)
                .hasMessageContaining("GITHUB");
    }

    @Test
    void raisesAuthWhenStoreReturnsBlankValue() {
        SecretStore secretStore = mock(SecretStore.class);
        when(secretStore.read("env:GIT_TOKEN")).thenReturn(Optional.of("  "));
        GitCredentialResolver resolver = new GitCredentialResolver(secretStore);

        assertThatThrownBy(() -> resolver.resolve("env:GIT_TOKEN", GitProviderType.GITHUB))
                .isInstanceOf(ProviderAuthException.class);
    }
}
