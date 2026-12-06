package ar.edu.utn.frc.tup.p4.configs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;

class GitHubTokenStartupCheckTest {

    @Test
    void warnsOnlyWhenNoServiceTokenIsConfigured() {
        GitHubRepositoryProperties anonymous = mock(GitHubRepositoryProperties.class);
        when(anonymous.authenticated()).thenReturn(false);
        GitHubRepositoryProperties authenticated = mock(GitHubRepositoryProperties.class);
        when(authenticated.authenticated()).thenReturn(true);

        assertThat(new GitHubTokenStartupCheck(anonymous).warnIfAnonymous()).isTrue();
        assertThat(new GitHubTokenStartupCheck(authenticated).warnIfAnonymous()).isFalse();
    }
}
