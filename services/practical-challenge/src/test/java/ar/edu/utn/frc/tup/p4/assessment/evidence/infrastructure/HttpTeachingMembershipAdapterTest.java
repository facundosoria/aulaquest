package ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.access.domain.exception.TeachingMembershipUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort.TeachingMembership;
import ar.edu.utn.frc.tup.p4.config.CohortOrganizationTestSupport;
import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.stubbing.Scenario;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** The fail-closed rules of the course teaching-membership adapter (issue #76). */
class HttpTeachingMembershipAdapterTest {

    private static final String COHORT = "11111111-1111-1111-1111-111111111111";
    private static final String USER = "22222222-2222-2222-2222-222222222222";
    private static final String PATH = "/api/course/course-cohorts/" + COHORT
            + "/teaching-memberships/" + USER;
    private static final String AUDIENCE = "course-service";
    private static final String SCOPE = "course.teaching-membership.read";
    private static final UUID ORGANIZATION = CohortOrganizationTestSupport.ORGANIZATION_ID;

    @RegisterExtension
    static WireMockExtension wireMock = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    private final ServiceTokenClient tokens = mock(ServiceTokenClient.class);
    private HttpTeachingMembershipAdapter adapter;

    @BeforeEach
    void setUp() {
        TeachingMembershipProperties properties = new TeachingMembershipProperties(
                "/api/course/course-cohorts/{courseCohortId}/teaching-memberships/{userId}",
                AUDIENCE, SCOPE, Duration.ofSeconds(2), Duration.ofSeconds(3));
        RestClient client = RestClient.builder().baseUrl(wireMock.baseUrl()).build();
        adapter = new HttpTeachingMembershipAdapter(client, tokens, properties,
                CohortOrganizationTestSupport.resolved());
        when(tokens.token(AUDIENCE, SCOPE, ORGANIZATION)).thenReturn("token-1");
    }

    private static String body(String cohort, String user, boolean active, String role) {
        return "{\"course_cohort_id\":\"" + cohort + "\",\"user_id\":\"" + user
                + "\",\"active\":" + active + ",\"role\":\"" + role + "\"}";
    }

    private void respond(int status, String body) {
        wireMock.stubFor(get(urlPathEqualTo(PATH)).willReturn(aResponse().withStatus(status)
                .withHeader("Content-Type", "application/json").withBody(body)));
    }

    @Test
    void confirmsAnActiveAssignedProfessorAndAReadOnlyTeacher() {
        respond(200, body(COHORT, USER, true, "PROFESSOR"));
        assertThat(adapter.teachingMembershipOf(COHORT, USER)).contains(
                new TeachingMembership(COHORT, USER, TeachingMembershipPort.TeachingRole.PROFESSOR));

        respond(200, body(COHORT, USER, true, "PROFESSOR_READ_ONLY"));
        assertThat(adapter.teachingMembershipOf(COHORT, USER)).contains(
                new TeachingMembership(COHORT, USER, TeachingMembershipPort.TeachingRole.PROFESSOR_READ_ONLY));
    }

    @Test
    void sendsTheCohortOrganizationBecauseCoursesScopesTheServicePrincipalByQueryParameter() {
        TeachingMembershipProperties properties = new TeachingMembershipProperties(
                "/api/course/course-cohorts/{courseCohortId}/teaching-memberships/{userId}",
                AUDIENCE, SCOPE, Duration.ofSeconds(2), Duration.ofSeconds(3));
        adapter = new HttpTeachingMembershipAdapter(RestClient.builder().baseUrl(wireMock.baseUrl()).build(),
                tokens, properties, cohortId -> ORGANIZATION);
        respond(200, body(COHORT, USER, true, "PROFESSOR"));

        assertThat(adapter.teachingMembershipOf(COHORT, USER)).isPresent();
        wireMock.verify(1, getRequestedFor(urlEqualTo(PATH + "?organization_id=" + ORGANIZATION)));
    }

    @Test
    void returnsTheGestorRoleForThePolicyToFilter() {
        respond(200, body(COHORT, USER, true, "GESTOR"));

        assertThat(adapter.teachingMembershipOf(COHORT, USER)).contains(
                new TeachingMembership(COHORT, USER, TeachingMembershipPort.TeachingRole.GESTOR));
    }

    @Test
    void deniesAnInactiveOrMismatchedOrUnknownRoleAnswer() {
        respond(200, body(COHORT, USER, false, "PROFESSOR"));
        assertThat(adapter.teachingMembershipOf(COHORT, USER)).isEmpty();

        respond(200, body(COHORT, "another-user", true, "PROFESSOR"));
        assertThat(adapter.teachingMembershipOf(COHORT, USER)).isEmpty();

        respond(200, body(COHORT, USER, true, "COORDINATOR"));
        assertThat(adapter.teachingMembershipOf(COHORT, USER)).isEmpty();
    }

    @Test
    void deniesTheUniformNotFoundAndTheRejectedScope() {
        respond(404, "{}");
        assertThat(adapter.teachingMembershipOf(COHORT, USER)).isEmpty();

        respond(403, "{}");
        assertThat(adapter.teachingMembershipOf(COHORT, USER)).isEmpty();
    }

    @Test
    void reportsAnUpstreamServerFailureAsUnavailableInsteadOfDenying() {
        respond(500, "{}");

        assertThatThrownBy(() -> adapter.teachingMembershipOf(COHORT, USER))
                .isInstanceOf(TeachingMembershipUnavailableException.class);
    }

    @Test
    void reportsATransportFailureAsUnavailableInsteadOfDenying() {
        wireMock.stubFor(get(urlPathEqualTo(PATH))
                .willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));

        assertThatThrownBy(() -> adapter.teachingMembershipOf(COHORT, USER))
                .isInstanceOf(TeachingMembershipUnavailableException.class);
    }

    @Test
    void reportsATokenOutageAsUnavailableInsteadOfDenying() {
        when(tokens.token(AUDIENCE, SCOPE, ORGANIZATION))
                .thenThrow(new ResourceAccessException("token endpoint down"));

        assertThatThrownBy(() -> adapter.teachingMembershipOf(COHORT, USER))
                .isInstanceOf(TeachingMembershipUnavailableException.class);
    }

    @Test
    void reportsAnOutageAfterTheTokenRefreshAsUnavailable() {
        wireMock.stubFor(get(urlPathEqualTo(PATH)).inScenario("auth-outage")
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(401)).willSetStateTo("fresh"));
        wireMock.stubFor(get(urlPathEqualTo(PATH)).inScenario("auth-outage")
                .whenScenarioStateIs("fresh")
                .willReturn(aResponse().withStatus(503)));
        when(tokens.token(AUDIENCE, SCOPE, ORGANIZATION)).thenReturn("stale", "fresh");

        assertThatThrownBy(() -> adapter.teachingMembershipOf(COHORT, USER))
                .isInstanceOf(TeachingMembershipUnavailableException.class);
        verify(tokens).invalidate(AUDIENCE, SCOPE, ORGANIZATION);
    }

    @Test
    void refreshesTheTokenOnceAfterAnUnauthorizedAnswer() {
        wireMock.stubFor(get(urlPathEqualTo(PATH)).inScenario("auth")
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(401)).willSetStateTo("fresh"));
        wireMock.stubFor(get(urlPathEqualTo(PATH)).inScenario("auth")
                .whenScenarioStateIs("fresh")
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody(body(COHORT, USER, true, "PROFESSOR"))));
        when(tokens.token(AUDIENCE, SCOPE, ORGANIZATION)).thenReturn("stale", "fresh");

        assertThat(adapter.teachingMembershipOf(COHORT, USER)).isPresent();
        verify(tokens).invalidate(AUDIENCE, SCOPE, ORGANIZATION);
        verify(tokens, times(2)).token(AUDIENCE, SCOPE, ORGANIZATION);
    }

    @Test
    void neverCallsTheCourseSourceWithoutIdentifiers() {
        assertThat(adapter.teachingMembershipOf(" ", USER)).isEmpty();
        assertThat(adapter.teachingMembershipOf(COHORT, null)).isEmpty();

        verifyNoInteractions(tokens);
        assertThat(wireMock.findAll(getRequestedFor(urlPathEqualTo(PATH)))).isEmpty();
    }
}
