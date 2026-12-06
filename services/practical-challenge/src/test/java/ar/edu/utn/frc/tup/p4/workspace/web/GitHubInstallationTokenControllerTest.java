package ar.edu.utn.frc.tup.p4.workspace.web;

import ar.edu.utn.frc.tup.p4.workspace.application.RepositoryReadTokenService;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.InvalidWorkspacePathException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github.GitHubInstallationTokenProvider;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.GitHubInstallationTokenRequest;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The persisted-resource read-token controller delegates to the authorization service. */
class GitHubInstallationTokenControllerTest {

    private RepositoryReadTokenService readTokenService;
    private GitHubInstallationTokenController controller;

    @BeforeEach
    void setUp() {
        readTokenService = mock(RepositoryReadTokenService.class);
        controller = new GitHubInstallationTokenController(readTokenService);
    }

    @Test
    void returnsTheMintedTokenWithTheExactWireNames() {
        Instant expiresAt = Instant.parse("2026-10-24T12:00:00Z");
        when(readTokenService.mint("2026-P4-BE/repo"))
                .thenReturn(new GitHubInstallationTokenProvider.ScopedToken("ghs-token", expiresAt));

        var response = controller.installationToken(
                new GitHubInstallationTokenRequest("2026-P4-BE/repo"));

        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().token()).isEqualTo("ghs-token");
        assertThat(response.getBody().expiresAt()).isEqualTo("2026-10-24T12:00:00Z");
        verify(readTokenService).mint("2026-P4-BE/repo");
    }

    @Test
    void propagatesAMalformedRepositoryForTheProblemHandler() {
        when(readTokenService.mint("no-separator")).thenThrow(new InvalidWorkspacePathException("malformed"));

        assertThatThrownBy(() -> controller.installationToken(new GitHubInstallationTokenRequest("no-separator")))
                .isInstanceOf(InvalidWorkspacePathException.class);
    }
}
