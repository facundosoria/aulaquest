package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git;

import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.UnsupportedProviderException;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class GitProviderFactoryTest {

    @Test
    void resolvesRegisteredProviderByType() {
        GitProviderPort github = provider(GitProviderType.GITHUB);
        GitProviderPort local = provider(GitProviderType.LOCAL);
        GitProviderFactory factory = new GitProviderFactory(List.of(github, local));

        assertThat(factory.getProvider(GitProviderType.GITHUB)).isSameAs(github);
        assertThat(factory.getProvider(GitProviderType.LOCAL)).isSameAs(local);
    }

    @Test
    void raisesUnsupportedProviderWhenTypeMissing() {
        GitProviderFactory factory = new GitProviderFactory(List.of(provider(GitProviderType.GITHUB)));

        assertThatThrownBy(() -> factory.getProvider(GitProviderType.GITLAB))
                .isInstanceOf(UnsupportedProviderException.class)
                .hasMessageContaining("GITLAB");
    }

    @Test
    void raisesUnsupportedProviderWhenNoAdaptersRegistered() {
        GitProviderFactory factory = new GitProviderFactory(List.of());

        assertThatThrownBy(() -> factory.getProvider(GitProviderType.GITHUB))
                .isInstanceOf(UnsupportedProviderException.class);
    }

    private GitProviderPort provider(GitProviderType type) {
        GitProviderPort provider = mock(GitProviderPort.class);
        when(provider.getProviderType()).thenReturn(type);
        return provider;
    }
}
