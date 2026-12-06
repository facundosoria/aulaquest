package ar.edu.utn.frc.tup.p4.workspace.infrastructure.users;

import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.ServiceClientProperties;
import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProfessorGitNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProfessorIdentityUnavailableException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class HttpUsersProfessorIdentityProviderTest {

    private static final String AUDIENCE = "users-service";
    private static final String SCOPES = "users.git-author.read";
    private static final UUID ORGANIZATION_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final String GIT_AUTHOR_URL = "https://gateway.test/api/users/profile/professor-1/git-author"
            + "?organization_id=" + ORGANIZATION_ID;

    private final ServiceTokenClient tokens = mock(ServiceTokenClient.class);
    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final HttpUsersProfessorIdentityProvider provider = new HttpUsersProfessorIdentityProvider(
            builder.build(), tokens, new ServiceClientProperties("https://gateway.test", "client", "unused"));

    @BeforeEach
    void bindsAnOrganizationForTheUsersCall() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION_ID.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        when(tokens.tokenForGatewayPeer(AUDIENCE, SCOPES, ORGANIZATION_ID)).thenReturn("opaque");
    }

    @AfterEach
    void clearsTheRequestContext() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void resolvesTheVerifiedProfessorIdentityWithTheMinimalScope() {
        server.expect(requestTo(GIT_AUTHOR_URL))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer opaque"))
                .andRespond(withSuccess("""
                        {"user_id":"professor-1","github_username":"Profesor-1","author_email":"professor@example.edu"}
                        """, MediaType.APPLICATION_JSON));

        var identity = provider.professorIdentityFor("professor-1");

        assertThat(identity.githubUsername()).isEqualTo("profesor-1");
        assertThat(identity.authorEmail()).isEqualTo("professor@example.edu");
        server.verify();
    }

    @Test
    void propagatesTheIncomingRequestId() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(IdentityHeaders.REQUEST_ID, "request-42");
        request.addHeader(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION_ID.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        server.expect(requestTo(GIT_AUTHOR_URL))
                .andExpect(header(IdentityHeaders.REQUEST_ID, "request-42"))
                .andRespond(withSuccess("""
                        {"user_id":"professor-1","github_username":"professor","author_email":"professor@example.edu"}
                        """, MediaType.APPLICATION_JSON));

        assertThat(provider.professorIdentityFor("professor-1").githubUsername()).isEqualTo("professor");
        server.verify();
    }

    @Test
    void doesNotReadTheStudentProfileOrLegajo() {
        server.expect(requestTo(GIT_AUTHOR_URL))
                .andRespond(withSuccess("""
                        {"user_id":"professor-1","github_username":"professor","author_email":"professor@example.edu"}
                        """, MediaType.APPLICATION_JSON));

        provider.professorIdentityFor("professor-1");

        server.verify();
    }

    @Test
    void rejectsAMismatchedPeerId() {
        server.expect(requestTo(GIT_AUTHOR_URL))
                .andRespond(withSuccess("""
                        {"user_id":"another-professor","github_username":"professor","author_email":"professor@example.edu"}
                        """, MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> provider.professorIdentityFor("professor-1"))
                .isInstanceOf(ProfessorIdentityUnavailableException.class);
    }

    @Test
    void rejectsAnIdentityWithoutUserId() {
        server.expect(requestTo(GIT_AUTHOR_URL))
                .andRespond(withSuccess("""
                        {"github_username":"professor","author_email":"professor@example.edu"}
                        """, MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> provider.professorIdentityFor("professor-1"))
                .isInstanceOf(ProfessorIdentityUnavailableException.class);
    }

    @Test
    void classifiesAMissingGitLoginAsABusinessPrerequisite() {
        server.expect(requestTo(GIT_AUTHOR_URL))
                .andRespond(withSuccess("""
                        {"user_id":"professor-1","author_email":"professor@example.edu"}
                        """, MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> provider.professorIdentityFor("professor-1"))
                .isInstanceOf(ProfessorGitNotConfiguredException.class);
    }

    @Test
    void classifiesAMissingAuthorEmailAsABusinessPrerequisite() {
        server.expect(requestTo(GIT_AUTHOR_URL))
                .andRespond(withSuccess("""
                        {"user_id":"professor-1","github_username":"professor"}
                        """, MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> provider.professorIdentityFor("professor-1"))
                .isInstanceOf(ProfessorGitNotConfiguredException.class);
    }

    @Test
    void invalidatesTheCachedServiceTokenOnUnauthorized() {
        server.expect(requestTo(GIT_AUTHOR_URL))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED));

        assertThatThrownBy(() -> provider.professorIdentityFor("professor-1"))
                .isInstanceOf(ProfessorIdentityUnavailableException.class);

        verify(tokens).invalidate(AUDIENCE, SCOPES, ORGANIZATION_ID);
    }

    @Test
    void invalidatesTheCachedServiceTokenOnForbidden() {
        server.expect(requestTo(GIT_AUTHOR_URL))
                .andRespond(withStatus(HttpStatus.FORBIDDEN));

        assertThatThrownBy(() -> provider.professorIdentityFor("professor-1"))
                .isInstanceOf(ProfessorIdentityUnavailableException.class);

        verify(tokens).invalidate(AUDIENCE, SCOPES, ORGANIZATION_ID);
    }

    @Test
    void doesNotInvalidateTheTokenOnAnotherServerFailure() {
        server.expect(requestTo(GIT_AUTHOR_URL))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        assertThatThrownBy(() -> provider.professorIdentityFor("professor-1"))
                .isInstanceOf(ProfessorIdentityUnavailableException.class);

        verify(tokens, never()).invalidate(AUDIENCE, SCOPES, ORGANIZATION_ID);
    }

    @Test
    void doesNotTurnATechnicalFailureIntoAMissingLink() {
        server.expect(requestTo(GIT_AUTHOR_URL))
                .andRespond(request -> {
                    throw new ResourceAccessException("the gateway is down");
                });

        assertThatThrownBy(() -> provider.professorIdentityFor("professor-1"))
                .isInstanceOf(ProfessorIdentityUnavailableException.class)
                .isNotInstanceOf(ProfessorGitNotConfiguredException.class);
    }

    @Test
    void mapsAMalformedUsersResponseToAnUnavailableIdentity() {
        server.expect(requestTo(GIT_AUTHOR_URL))
                .andRespond(withSuccess("{malformed", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> provider.professorIdentityFor("professor-1"))
                .isInstanceOf(ProfessorIdentityUnavailableException.class);
    }

    @Test
    void mapsAnEmptyUsersResponseToAnUnavailableIdentity() {
        server.expect(requestTo(GIT_AUTHOR_URL))
                .andRespond(withStatus(HttpStatus.NO_CONTENT));

        assertThatThrownBy(() -> provider.professorIdentityFor("professor-1"))
                .isInstanceOf(ProfessorIdentityUnavailableException.class);
    }

    @Test
    void mapsAFailingServiceTokenToAnUnavailableIdentity() {
        when(tokens.tokenForGatewayPeer(AUDIENCE, SCOPES, ORGANIZATION_ID))
                .thenThrow(new IllegalStateException("no token"));

        assertThatThrownBy(() -> provider.professorIdentityFor("professor-1"))
                .isInstanceOf(ProfessorIdentityUnavailableException.class);
    }
}
