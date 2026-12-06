package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.backoffice;

import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;
import ar.edu.utn.frc.tup.p4.workspace.domain.OrganizationGitRepositoryConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.OrganizationGitRepositoryInoperableException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.OrganizationTemplateGitProperties;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** One adapter instance keeps organizations A and B independent and never caches. */
class BackofficeOrganizationGitRepositoryConfigAdapterTenantTest {

    private static final UUID ORGANIZATION_A = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID ORGANIZATION_B = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final String BASE = "https://gateway.test";
    private static final String PATH = "/api/backoffice/git-integrations/organization-repository/resolved";

    private final ServiceTokenClient tokens = mock(ServiceTokenClient.class);
    private final OrganizationTemplateGitProperties properties = new OrganizationTemplateGitProperties();
    private final RestClient.Builder builder = RestClient.builder().baseUrl(BASE);

    @BeforeEach
    void setUp() {
        when(tokens.token("backoffice-service", "backoffice.git.organization-repository.read"))
                .thenReturn("opaque");
    }

    @Test
    void resolvesTwoOrganizationsIndependentlyOnTheSameInstance() {
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo(endpoint(ORGANIZATION_A))).andRespond(
                withSuccess(body(ORGANIZATION_A, "org-a"), MediaType.APPLICATION_JSON));
        server.expect(requestTo(endpoint(ORGANIZATION_B))).andRespond(
                withSuccess(body(ORGANIZATION_B, "org-b"), MediaType.APPLICATION_JSON));
        BackofficeOrganizationGitRepositoryConfigAdapter adapter =
                new BackofficeOrganizationGitRepositoryConfigAdapter(builder.build(), tokens, properties);

        OrganizationGitRepositoryConfig a = adapter.resolve(ORGANIZATION_A);
        OrganizationGitRepositoryConfig b = adapter.resolve(ORGANIZATION_B);

        assertThat(a.organization()).isEqualTo("org-a");
        assertThat(b.organization()).isEqualTo("org-b");
        server.verify();
    }

    @Test
    void aDisabledOrganizationNeverServesThePreviousResolution() {
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo(endpoint(ORGANIZATION_A))).andRespond(
                withSuccess(body(ORGANIZATION_A, "org-a"), MediaType.APPLICATION_JSON));
        server.expect(requestTo(endpoint(ORGANIZATION_A))).andRespond(withStatus(HttpStatus.CONFLICT));
        BackofficeOrganizationGitRepositoryConfigAdapter adapter =
                new BackofficeOrganizationGitRepositoryConfigAdapter(builder.build(), tokens, properties);

        assertThat(adapter.resolve(ORGANIZATION_A).organization()).isEqualTo("org-a");
        assertThatThrownBy(() -> adapter.resolve(ORGANIZATION_A))
                .isInstanceOf(OrganizationGitRepositoryInoperableException.class);
        server.verify();
    }

    private static String endpoint(UUID organizationId) {
        return BASE + PATH + "?organization_id=" + organizationId;
    }

    private static String body(UUID organizationId, String login) {
        return """
                {"provider":"GITHUB","organization":"%s","organization_id":"%s",
                 "api_base_url":"https://api.github.com","installation_id":42}
                """.formatted(login, organizationId);
    }
}
