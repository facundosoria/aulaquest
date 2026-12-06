package ar.edu.utn.frc.tup.p4.workspace.infrastructure.users;

import ar.edu.utn.frc.tup.p4.config.ServiceClientProperties;
import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.StudentIdentityUnavailableException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.UUID;

import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;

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
import org.springframework.http.HttpMethod;

class HttpUsersStudentIdentityProviderTest {

    private static final UUID ORGANIZATION_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");

    private static final String ORGANIZATION_QUERY = "?organization_id=" + ORGANIZATION_ID;

    private final ServiceTokenClient tokens = mock(ServiceTokenClient.class);
    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final HttpUsersStudentIdentityProvider provider = new HttpUsersStudentIdentityProvider(builder.build(),
            tokens, new ServiceClientProperties("https://gateway.test", "client", "unused"));

    @Test
    void resolvesLegajoAndVerifiedAuthorWithTheMergedUsersContracts() {
        when(tokens.tokenForGatewayPeer("users-service", "users.profile.read users.legajo.read users.git-author.read", ORGANIZATION_ID))
                .thenReturn("opaque");
        server.expect(requestTo("https://gateway.test/api/users/profile/student-1" + ORGANIZATION_QUERY))
                .andExpect(method(HttpMethod.GET)).andExpect(header("Authorization", "Bearer opaque"))
                .andRespond(withSuccess("{\"legajo\":\"12345678\"}", MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://gateway.test/api/users/profile/student-1/git-author" + ORGANIZATION_QUERY))
                .andExpect(method(HttpMethod.GET)).andExpect(header("Authorization", "Bearer opaque"))
                .andRespond(withSuccess("""
                        {"user_id":"student-1","github_username":"verified-login","author_email":"verified@example.edu"}
                        """, MediaType.APPLICATION_JSON));

        var identity = provider.studentIdentityFor("student-1", ORGANIZATION_ID);

        assertThat(identity.recordNumber()).isEqualTo("12345678");
        assertThat(identity.githubLogin()).isEqualTo("verified-login");
        assertThat(identity.githubEmail()).isEqualTo("verified@example.edu");
        server.verify();
    }

    @Test
    void rejectsAMismatchedPeerId() {
        when(tokens.tokenForGatewayPeer("users-service", "users.profile.read users.legajo.read users.git-author.read", ORGANIZATION_ID))
                .thenReturn("opaque");
        server.expect(requestTo("https://gateway.test/api/users/profile/student-1" + ORGANIZATION_QUERY))
                .andRespond(withSuccess("{\"legajo\":\"12345678\"}", MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://gateway.test/api/users/profile/student-1/git-author" + ORGANIZATION_QUERY))
                .andRespond(withSuccess("""
                        {"user_id":"another-student","github_username":"verified-login","author_email":"verified@example.edu"}
                        """, MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> provider.studentIdentityFor("student-1", ORGANIZATION_ID))
                .isInstanceOf(StudentIdentityUnavailableException.class);
    }

    @AfterEach
    void clearsTheRequestContext() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void invalidatesTheCachedServiceTokenOnUnauthorized() {
        when(tokens.tokenForGatewayPeer("users-service", "users.profile.read users.legajo.read users.git-author.read", ORGANIZATION_ID))
                .thenReturn("opaque");
        server.expect(requestTo("https://gateway.test/api/users/profile/student-1" + ORGANIZATION_QUERY))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED));

        assertThatThrownBy(() -> provider.studentIdentityFor("student-1", ORGANIZATION_ID))
                .isInstanceOf(StudentIdentityUnavailableException.class);

        verify(tokens).invalidate("users-service", "users.profile.read users.legajo.read users.git-author.read", ORGANIZATION_ID);
    }

    @Test
    void invalidatesTheCachedServiceTokenOnForbidden() {
        when(tokens.tokenForGatewayPeer("users-service", "users.profile.read users.legajo.read users.git-author.read", ORGANIZATION_ID))
                .thenReturn("opaque");
        server.expect(requestTo("https://gateway.test/api/users/profile/student-1" + ORGANIZATION_QUERY))
                .andRespond(withStatus(HttpStatus.FORBIDDEN));

        assertThatThrownBy(() -> provider.studentIdentityFor("student-1", ORGANIZATION_ID))
                .isInstanceOf(StudentIdentityUnavailableException.class);

        verify(tokens).invalidate("users-service", "users.profile.read users.legajo.read users.git-author.read", ORGANIZATION_ID);
    }

    @Test
    void doesNotInvalidateTheTokenOnAnOtherServerFailure() {
        when(tokens.tokenForGatewayPeer("users-service", "users.profile.read users.legajo.read users.git-author.read", ORGANIZATION_ID))
                .thenReturn("opaque");
        server.expect(requestTo("https://gateway.test/api/users/profile/student-1" + ORGANIZATION_QUERY))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        assertThatThrownBy(() -> provider.studentIdentityFor("student-1", ORGANIZATION_ID))
                .isInstanceOf(StudentIdentityUnavailableException.class);

        verify(tokens, never()).invalidate("users-service", "users.profile.read users.legajo.read users.git-author.read", ORGANIZATION_ID);
    }

    @Test
    void wrapsAnOtherTransportFailureAsAnUnavailableIdentity() {
        when(tokens.tokenForGatewayPeer("users-service", "users.profile.read users.legajo.read users.git-author.read", ORGANIZATION_ID))
                .thenReturn("opaque");
        server.expect(requestTo("https://gateway.test/api/users/profile/student-1" + ORGANIZATION_QUERY))
                .andRespond(request -> {
                    throw new ResourceAccessException("the gateway is down");
                });

        assertThatThrownBy(() -> provider.studentIdentityFor("student-1", ORGANIZATION_ID))
                .isInstanceOf(StudentIdentityUnavailableException.class);

        verify(tokens, never()).invalidate("users-service", "users.profile.read users.legajo.read users.git-author.read", ORGANIZATION_ID);
    }

    @Test
    void mapsAMalformedTokenResponseFromTheRealTokenClientToAnUnavailableIdentity() {
        ServiceClientProperties credentials =
                new ServiceClientProperties("https://gateway.test", "client", "secret");
        ServiceTokenClient realTokens = new ServiceTokenClient((audience, scopes, actor, organizationId) -> {
            throw new IllegalStateException("shared service token could not be issued");
        });
        HttpUsersStudentIdentityProvider malformedTokenProvider = new HttpUsersStudentIdentityProvider(
                builder.build(), realTokens, credentials);

        assertThatThrownBy(() -> malformedTokenProvider.studentIdentityFor("student-1", ORGANIZATION_ID))
                .isInstanceOf(StudentIdentityUnavailableException.class)
                .hasMessage("The Users student identity is unavailable")
                .hasCauseInstanceOf(IllegalStateException.class);
    }

    @Test
    void mapsAMalformedUsersResponseToAnUnavailableIdentity() {
        when(tokens.tokenForGatewayPeer("users-service", "users.profile.read users.legajo.read users.git-author.read", ORGANIZATION_ID))
                .thenReturn("opaque");
        server.expect(requestTo("https://gateway.test/api/users/profile/student-1" + ORGANIZATION_QUERY))
                .andRespond(withSuccess("{malformed", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> provider.studentIdentityFor("student-1", ORGANIZATION_ID))
                .isInstanceOf(StudentIdentityUnavailableException.class)
                .hasMessage("The Users student identity is unavailable");
    }

    @Test
    void failsWhenTheProfileHasNoRecordNumber() {
        when(tokens.tokenForGatewayPeer("users-service", "users.profile.read users.legajo.read users.git-author.read", ORGANIZATION_ID))
                .thenReturn("opaque");
        server.expect(requestTo("https://gateway.test/api/users/profile/student-1" + ORGANIZATION_QUERY))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> provider.studentIdentityFor("student-1", ORGANIZATION_ID))
                .isInstanceOf(StudentIdentityUnavailableException.class);
    }

    @Test
    void keepsTheIdentityWhenTheGitAuthorOmitsTheGitAccountFields() {
        when(tokens.tokenForGatewayPeer("users-service", "users.profile.read users.legajo.read users.git-author.read", ORGANIZATION_ID))
                .thenReturn("opaque");
        server.expect(requestTo("https://gateway.test/api/users/profile/student-1" + ORGANIZATION_QUERY))
                .andRespond(withSuccess("{\"legajo\":\"12345678\"}", MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://gateway.test/api/users/profile/student-1/git-author" + ORGANIZATION_QUERY))
                .andRespond(withSuccess("{\"user_id\":\"student-1\"}", MediaType.APPLICATION_JSON));

        var identity = provider.studentIdentityFor("student-1", ORGANIZATION_ID);

        assertThat(identity.recordNumber()).isEqualTo("12345678");
        assertThat(identity.githubLogin()).isNull();
        assertThat(identity.githubEmail()).isNull();
        assertThatThrownBy(() -> identity.requireConfiguredFor(
                ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType.GITHUB))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.workspace.domain.exception
                        .StudentGitNotConfiguredException.class);
    }

    @Test
    void failsWhenTheGitAuthorOmitsTheUserId() {
        when(tokens.tokenForGatewayPeer("users-service", "users.profile.read users.legajo.read users.git-author.read", ORGANIZATION_ID))
                .thenReturn("opaque");
        server.expect(requestTo("https://gateway.test/api/users/profile/student-1" + ORGANIZATION_QUERY))
                .andRespond(withSuccess("{\"legajo\":\"12345678\"}", MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://gateway.test/api/users/profile/student-1/git-author" + ORGANIZATION_QUERY))
                .andRespond(withSuccess("""
                        {"github_username":"verified-login","author_email":"verified@example.edu"}
                        """, MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> provider.studentIdentityFor("student-1", ORGANIZATION_ID))
                .isInstanceOf(StudentIdentityUnavailableException.class);
    }

    @Test
    void forwardsTheInboundRequestIdAsTheCorrelationHeader() {
        when(tokens.tokenForGatewayPeer("users-service", "users.profile.read users.legajo.read users.git-author.read", ORGANIZATION_ID))
                .thenReturn("opaque");
        MockHttpServletRequest inbound = new MockHttpServletRequest();
        inbound.addHeader(IdentityHeaders.REQUEST_ID, "corr-123");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(inbound));
        server.expect(requestTo("https://gateway.test/api/users/profile/student-1" + ORGANIZATION_QUERY))
                .andExpect(header("X-Request-Id", "corr-123"))
                .andRespond(withSuccess("{\"legajo\":\"12345678\"}", MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://gateway.test/api/users/profile/student-1/git-author" + ORGANIZATION_QUERY))
                .andExpect(header("X-Request-Id", "corr-123"))
                .andRespond(withSuccess("""
                        {"user_id":"student-1","github_username":"verified-login","author_email":"verified@example.edu"}
                        """, MediaType.APPLICATION_JSON));

        assertThat(provider.studentIdentityFor("student-1", ORGANIZATION_ID).recordNumber()).isEqualTo("12345678");
        server.verify();
    }
}
