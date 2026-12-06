package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.config.PersistedOrganizationLookup;
import ar.edu.utn.frc.tup.p4.config.ServiceClientProperties;
import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.delete;
import static com.github.tomakehurst.wiremock.client.WireMock.deleteRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class HttpUsersAssessmentAccessTokenRevokerTest {

    private static final String ASSESSMENT_TOKEN_PATH = "/api/users/auth/assessment-tokens/attempt-23";
    private static final UUID ORGANIZATION_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");

    @RegisterExtension
    static WireMockExtension wireMock = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    @Test
    void deletesAttemptTokenWithThePersistedOrganizationServiceToken() {
        wireMock.stubFor(delete(urlPathEqualTo(ASSESSMENT_TOKEN_PATH))
                .willReturn(aResponse().withStatus(204)));
        ServiceTokenProvider provider = mock(ServiceTokenProvider.class);
        when(provider.token("users-service", List.of("users.assessment.issue"), null, ORGANIZATION_ID))
                .thenReturn("users-service-token");

        revoker(provider).revoke("attempt-23");

        wireMock.verify(deleteRequestedFor(urlPathEqualTo(ASSESSMENT_TOKEN_PATH))
                .withQueryParam("organization_id", equalTo(ORGANIZATION_ID.toString()))
                .withHeader("Authorization", equalTo("Bearer users-service-token")));
        verify(provider).token("users-service", List.of("users.assessment.issue"), null, ORGANIZATION_ID);
    }

    @Test
    void aCredentialThatIsAlreadyGoneCountsAsRevoked() {
        wireMock.stubFor(delete(urlPathEqualTo(ASSESSMENT_TOKEN_PATH))
                .willReturn(aResponse().withStatus(404)));

        revoker((audience, scopes, actor, organizationId) -> "users-service-token").revoke("attempt-23");

        wireMock.verify(1, deleteRequestedFor(urlPathEqualTo(ASSESSMENT_TOKEN_PATH)));
    }

    @Test
    void propagatesAUsersRejection() {
        wireMock.stubFor(delete(urlPathEqualTo(ASSESSMENT_TOKEN_PATH))
                .willReturn(aResponse().withStatus(401)));

        assertThatThrownBy(() -> revoker((audience, scopes, actor, organizationId) -> "rejected-token")
                .revoke("attempt-23"))
                .isInstanceOf(org.springframework.web.client.RestClientResponseException.class);
    }

    private HttpUsersAssessmentAccessTokenRevoker revoker(ServiceTokenProvider provider) {
        RestClient http = RestClient.builder().baseUrl(wireMock.baseUrl()).build();
        ServiceClientProperties properties = new ServiceClientProperties(wireMock.baseUrl(), "practice-service",
                "secret");
        PersistedOrganizationLookup organizations = mock(PersistedOrganizationLookup.class);
        when(organizations.ofAttempt("attempt-23")).thenReturn(Optional.of(ORGANIZATION_ID));
        return new HttpUsersAssessmentAccessTokenRevoker(http, new ServiceTokenClient(provider), properties,
                organizations);
    }
}
