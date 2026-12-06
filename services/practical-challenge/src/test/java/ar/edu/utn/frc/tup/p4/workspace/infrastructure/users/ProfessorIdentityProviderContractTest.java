package ar.edu.utn.frc.tup.p4.workspace.infrastructure.users;

import ar.edu.utn.frc.tup.p4.config.ServiceClientProperties;
import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;
import ar.edu.utn.frc.tup.p4.workspace.application.port.ProfessorIdentityProvider;
import ar.edu.utn.frc.tup.p4.workspace.domain.ProfessorIdentity;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProfessorGitNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProfessorIdentityUnavailableException;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * Locks the small Users {@code /git-author} contract the professor resolver
 * depends on: snake_case fields, the same user id and no legajo requirement.
 */
class ProfessorIdentityProviderContractTest {

    private static final UUID ORGANIZATION_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final String URL = "https://gateway.test/api/users/profile/professor-1/git-author"
            + "?organization_id=" + ORGANIZATION_ID;

    private final ServiceTokenClient tokens = mock(ServiceTokenClient.class);
    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final ProfessorIdentityProvider provider = new HttpUsersProfessorIdentityProvider(
            builder.build(), tokens, new ServiceClientProperties("https://gateway.test", "client", "unused"));

    @Test
    void acceptsThePublishedGitAuthorPayload() {
        when(tokens.tokenForGatewayPeer("users-service", "users.git-author.read", ORGANIZATION_ID))
                .thenReturn("opaque");
        server.expect(requestTo(URL)).andRespond(withSuccess("""
                {"user_id":"professor-1","github_username":"professor","author_email":"professor@example.edu"}
                """, MediaType.APPLICATION_JSON));

        ProfessorIdentity identity = provider.professorIdentityFor("professor-1", ORGANIZATION_ID);

        assertThat(identity).isEqualTo(
                new ProfessorIdentity("professor", "professor@example.edu"));
    }

    @Test
    void classifiesAnIncompleteLinkAsAMissingConfiguration() {
        when(tokens.tokenForGatewayPeer("users-service", "users.git-author.read", ORGANIZATION_ID))
                .thenReturn("opaque");
        server.expect(requestTo(URL)).andRespond(withSuccess("{\"user_id\":\"professor-1\"}",
                MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> provider.professorIdentityFor("professor-1", ORGANIZATION_ID))
                .isInstanceOf(ProfessorGitNotConfiguredException.class)
                .isNotInstanceOf(ProfessorIdentityUnavailableException.class);
    }
}
