package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.application.AssessmentAccessToken;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentUnavailableException;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.config.PersistedOrganizationLookup;
import ar.edu.utn.frc.tup.p4.config.ServiceClientProperties;
import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.serverError;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class HttpUsersAssessmentAccessTokenAdapterTest {

    private static final String ASSESSMENT_TOKEN_PATH = "/api/users/auth/assessment-tokens";
    private static final Instant DEADLINE = Instant.parse("2026-10-09T14:00:00Z");
    private static final UUID ORGANIZATION_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");

    @RegisterExtension
    static WireMockExtension wireMock = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    @Test
    void issuesAttemptTokenWithThePersistedOrganizationAndSnakeCaseContract() {
        wireMock.stubFor(post(urlPathEqualTo(ASSESSMENT_TOKEN_PATH))
                .willReturn(okJson("""
                        {"access_token":"assessment-jwt","token_type":"Bearer",
                         "expires_at":"2026-10-09T14:00:00Z","jti":"token-id-1"}
                        """)));
        ServiceTokenProvider provider = mock(ServiceTokenProvider.class);
        when(provider.token("users-service", List.of("users.assessment.issue"), null, ORGANIZATION_ID))
                .thenReturn("users-service-token");

        AssessmentAccessToken token = adapter(provider).issue("student-17", "attempt-23", DEADLINE);

        assertThat(token).isEqualTo(new AssessmentAccessToken("assessment-jwt", "Bearer", DEADLINE, "token-id-1"));
        assertThat(token.toString()).doesNotContain("assessment-jwt");
        wireMock.verify(postRequestedFor(urlPathEqualTo(ASSESSMENT_TOKEN_PATH))
                .withQueryParam("organization_id", equalTo(ORGANIZATION_ID.toString()))
                .withHeader("Authorization", equalTo("Bearer users-service-token"))
                .withRequestBody(matchingJsonPath("$.student_id", equalTo("student-17")))
                .withRequestBody(matchingJsonPath("$.attempt_id", equalTo("attempt-23")))
                .withRequestBody(matchingJsonPath("$.expires_at", equalTo(DEADLINE.toString())))
                .withRequestBody(matchingJsonPath("$.audience", equalTo("practical-challenge-service")))
                .withRequestBody(matchingJsonPath("$.scopes[0]", equalTo("assessment.ingest")))
                .withRequestBody(matchingJsonPath("$.scopes[1]", equalTo("assessment.git")))
                .withRequestBody(matchingJsonPath("$.scopes[2]", equalTo("assessment.ai")))
                .withRequestBody(matchingJsonPath("$.scopes[3]", equalTo("assessment.submit"))));
        verify(provider).token("users-service", List.of("users.assessment.issue"), null, ORGANIZATION_ID);
    }

    @Test
    void mapsUsersFailuresToUnavailableWithoutForwardingTheRemoteBody() {
        wireMock.stubFor(post(urlPathEqualTo(ASSESSMENT_TOKEN_PATH))
                .willReturn(serverError().withBody("private upstream error")));

        assertThatThrownBy(() -> adapter((audience, scopes, actor, organizationId) -> "users-service-token")
                .issue("student-17", "attempt-23", DEADLINE))
                .isInstanceOf(AssessmentUnavailableException.class)
                .hasMessage("Users could not issue an assessment token")
                .hasMessageNotContaining("private upstream error");
    }

    @Test
    void refusesATokenThatExpiresAfterTheAttemptDeadline() {
        wireMock.stubFor(post(urlPathEqualTo(ASSESSMENT_TOKEN_PATH))
                .willReturn(okJson("""
                        {"access_token":"assessment-jwt","token_type":"Bearer",
                         "expires_at":"2026-10-09T14:00:01Z","jti":"token-id-1"}
                        """)));

        assertThatThrownBy(() -> adapter((audience, scopes, actor, organizationId) -> "users-service-token")
                .issue("student-17", "attempt-23", DEADLINE))
                .isInstanceOf(AssessmentUnavailableException.class)
                .hasMessage("Users did not return a usable assessment token");
    }

    private HttpUsersAssessmentAccessTokenAdapter adapter(ServiceTokenProvider provider) {
        RestClient http = RestClient.builder().baseUrl(wireMock.baseUrl()).build();
        ServiceClientProperties properties = new ServiceClientProperties(wireMock.baseUrl(), "practice-service",
                "secret");
        PersistedOrganizationLookup organizations = mock(PersistedOrganizationLookup.class);
        when(organizations.ofAttempt("attempt-23")).thenReturn(Optional.of(ORGANIZATION_ID));
        return new HttpUsersAssessmentAccessTokenAdapter(http, new ServiceTokenClient(provider), properties,
                organizations);
    }
}
