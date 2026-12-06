package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.backoffice;

import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.OrganizationGitRepositoryConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.OrganizationGitRepositoryInoperableException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.OrganizationGitRepositoryNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.OrganizationGitRepositoryUnavailableException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.OrganizationTemplateGitProperties;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.net.URI;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class BackofficeOrganizationGitRepositoryConfigAdapterTest {

    private static final UUID ORGANIZATION = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final String PATH = "/api/backoffice/git-integrations/organization-repository/resolved";
    private static final String AUDIENCE = "backoffice-service";
    private static final String SCOPE = "backoffice.git.organization-repository.read";
    private static final String ENDPOINT =
            "https://gateway.test" + PATH + "?organization_id=" + ORGANIZATION;

    private final ServiceTokenClient tokens = mock(ServiceTokenClient.class);
    private final OrganizationTemplateGitProperties properties = new OrganizationTemplateGitProperties();
    private RestClient.Builder builder;

    @BeforeEach
    void setUp() {
        builder = RestClient.builder().baseUrl("https://gateway.test");
        when(tokens.token(AUDIENCE, SCOPE, ORGANIZATION)).thenReturn("opaque");
    }

    private BackofficeOrganizationGitRepositoryConfigAdapter adapter() {
        return new BackofficeOrganizationGitRepositoryConfigAdapter(builder.build(), tokens, properties);
    }

    private MockRestServiceServer server() {
        builder = RestClient.builder().baseUrl("https://gateway.test");
        return MockRestServiceServer.bindTo(builder).build();
    }

    private static String body(String organizationId) {
        return """
                {"provider":"GITHUB","organization":"challenge-templates-dev",
                 "organization_id":"%s",
                 "api_base_url":"https://api.github.com","installation_id":12345678}
                """.formatted(organizationId);
    }

    @Test
    void resolvesTheExactEndpointAudienceScopeAndWireContract() {
        MockRestServiceServer server = server();
        server.expect(requestTo(ENDPOINT))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer opaque"))
                .andRespond(withSuccess(body(ORGANIZATION.toString()), MediaType.APPLICATION_JSON));

        OrganizationGitRepositoryConfig config = adapter().resolve(ORGANIZATION);

        assertThat(config).isEqualTo(new OrganizationGitRepositoryConfig(GitProviderType.GITHUB,
                "challenge-templates-dev", URI.create("https://api.github.com"), 12345678L));
        server.verify();
        verify(tokens).token(AUDIENCE, SCOPE, ORGANIZATION);
    }

    @Test
    void rejectsAResponseOfAnotherOrganizationWithoutServingIt() {
        MockRestServiceServer server = server();
        server.expect(requestTo(ENDPOINT)).andRespond(withSuccess(
                body("22222222-2222-2222-2222-222222222222"), MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> adapter().resolve(ORGANIZATION))
                .isInstanceOf(OrganizationGitRepositoryUnavailableException.class);
        server.verify();
    }

    @Test
    void rejectsAResponseWithoutTheOrganizationIdentity() {
        MockRestServiceServer server = server();
        server.expect(requestTo(ENDPOINT)).andRespond(withSuccess("""
                {"provider":"GITHUB","organization":"org","api_base_url":"https://api.github.com",
                 "installation_id":1}
                """, MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> adapter().resolve(ORGANIZATION))
                .isInstanceOf(OrganizationGitRepositoryUnavailableException.class);
        server.verify();
    }

    @Test
    void refusesANullOrganizationBeforeCallingTheGateway() {
        assertThatThrownBy(() -> adapter().resolve(null))
                .isInstanceOf(OrganizationGitRepositoryUnavailableException.class);
        verifyNoInteractions(tokens);
    }

    @Test
    void mapsNotFoundToNotConfigured() {
        MockRestServiceServer server = server();
        server.expect(requestTo(ENDPOINT)).andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThatThrownBy(() -> adapter().resolve(ORGANIZATION))
                .isInstanceOf(OrganizationGitRepositoryNotConfiguredException.class);
        server.verify();
    }

    @Test
    void mapsConflictToInoperableWithoutServingAStaleValue() {
        MockRestServiceServer server = server();
        server.expect(requestTo(ENDPOINT))
                .andRespond(withSuccess(body(ORGANIZATION.toString()), MediaType.APPLICATION_JSON));
        server.expect(requestTo(ENDPOINT)).andRespond(withStatus(HttpStatus.CONFLICT));
        BackofficeOrganizationGitRepositoryConfigAdapter adapter = adapter();

        assertThat(adapter.resolve(ORGANIZATION)).isNotNull();
        assertThatThrownBy(() -> adapter.resolve(ORGANIZATION))
                .isInstanceOf(OrganizationGitRepositoryInoperableException.class);
        server.verify();
    }

    @Test
    void mapsRejectedCredentialsToUnavailableAndInvalidatesTheToken() {
        for (HttpStatus status : new HttpStatus[] {HttpStatus.UNAUTHORIZED, HttpStatus.FORBIDDEN}) {
            MockRestServiceServer server = server();
            server.expect(requestTo(ENDPOINT)).andRespond(withStatus(status));

            assertThatThrownBy(() -> adapter().resolve(ORGANIZATION))
                    .isInstanceOf(OrganizationGitRepositoryUnavailableException.class);
            server.verify();
        }
        verify(tokens, times(2)).invalidate(AUDIENCE, SCOPE, ORGANIZATION);
    }

    @Test
    void mapsServerErrorAndTimeoutToUnavailable() {
        MockRestServiceServer server = server();
        server.expect(requestTo(ENDPOINT)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        assertThatThrownBy(() -> adapter().resolve(ORGANIZATION))
                .isInstanceOf(OrganizationGitRepositoryUnavailableException.class);
        server.verify();

        MockRestServiceServer timeout = server();
        timeout.expect(requestTo(ENDPOINT)).andRespond(withException(new IOException("offline")));
        assertThatThrownBy(() -> adapter().resolve(ORGANIZATION))
                .isInstanceOf(OrganizationGitRepositoryUnavailableException.class);
        timeout.verify();
    }

    @Test
    void mapsMalformedAndIncompletePayloadsToUnavailable() {
        for (String body : new String[] {
                "{malformed",
                "{\"provider\":\"GITHUB\",\"organization\":\"org\",\"organization_id\":\""
                        + ORGANIZATION + "\",\"api_base_url\":\"https://api.github.com\"}",
                "{\"provider\":\"GITHUB\",\"organization\":\" \",\"organization_id\":\""
                        + ORGANIZATION + "\",\"api_base_url\":\"https://api.github.com\",\"installation_id\":1}",
                "{\"provider\":\"GITHUB\",\"organization\":\"org\",\"organization_id\":\""
                        + ORGANIZATION + "\",\"api_base_url\":\"not a uri\",\"installation_id\":1}",
                "{\"provider\":\"GITHUB\",\"organization\":\"org\",\"organization_id\":\""
                        + ORGANIZATION + "\",\"api_base_url\":\"https://api.github.com\",\"installation_id\":0}"}) {
            MockRestServiceServer server = server();
            server.expect(requestTo(ENDPOINT)).andRespond(withSuccess(body, MediaType.APPLICATION_JSON));

            assertThatThrownBy(() -> adapter().resolve(ORGANIZATION))
                    .isInstanceOf(OrganizationGitRepositoryUnavailableException.class);
            server.verify();
        }
    }

    @Test
    void mapsUnsupportedProviderToInoperable() {
        MockRestServiceServer server = server();
        server.expect(requestTo(ENDPOINT)).andRespond(withSuccess("""
                {"provider":"GITLAB","organization":"org","organization_id":"%s",
                 "api_base_url":"https://gitlab.example/api","installation_id":5}
                """.formatted(ORGANIZATION), MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> adapter().resolve(ORGANIZATION))
                .isInstanceOf(OrganizationGitRepositoryInoperableException.class);
        server.verify();
    }

    @Test
    void refusesToCallTheGatewayWhenTheEndpointOrTokenSelectorsAreBlank() {
        properties.getOrganizationRepository().setScope(" ");

        assertThatThrownBy(() -> adapter().resolve(ORGANIZATION))
                .isInstanceOf(OrganizationGitRepositoryUnavailableException.class);
        verifyNoInteractions(tokens);
    }
}
