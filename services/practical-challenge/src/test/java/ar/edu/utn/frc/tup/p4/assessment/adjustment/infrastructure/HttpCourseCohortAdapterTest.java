package ar.edu.utn.frc.tup.p4.assessment.adjustment.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.CourseCohortUnavailableException;
import ar.edu.utn.frc.tup.p4.config.CohortOrganizationTestSupport;
import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.github.tomakehurst.wiremock.stubbing.Scenario;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.web.client.RestClient;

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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The adapter reads ARCHIVED as closed and never reads a failure as an open course. */
class HttpCourseCohortAdapterTest {

    private static final String COHORT = "11111111-1111-1111-1111-111111111111";
    private static final String PATH = "/api/course/course-cohorts/" + COHORT;
    private static final String AUDIENCE = "course-service";
    private static final String SCOPE = "course.cohorts.read";
    private static final UUID ORGANIZATION = UUID.fromString("00000000-0000-4000-8000-000000000002");

    @RegisterExtension
    static WireMockExtension wireMock = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    private final ServiceTokenClient tokens = mock(ServiceTokenClient.class);
    private HttpCourseCohortAdapter adapter;

    @BeforeEach
    void setUp() {
        CourseCohortProperties properties = new CourseCohortProperties(true,
                "/api/course/course-cohorts/{courseCohortId}", AUDIENCE, SCOPE);
        adapter = new HttpCourseCohortAdapter(RestClient.builder().baseUrl(wireMock.baseUrl()).build(), tokens,
                properties, CohortOrganizationTestSupport.resolved());
        when(tokens.token(AUDIENCE, SCOPE, ORGANIZATION)).thenReturn("token-1");
    }

    private void respond(int status, String body) {
        wireMock.stubFor(get(urlPathEqualTo(PATH)).willReturn(aResponse().withStatus(status)
                .withHeader("Content-Type", "application/json").withBody(body)));
    }

    @Test
    void anArchivedCohortIsClosed() {
        respond(200, "{\"id\":\"" + COHORT + "\",\"status\":\"ARCHIVED\"}");

        assertThat(adapter.isClosed(COHORT)).isTrue();
    }

    @Test
    void sendsTheCohortOrganizationBecauseCoursesScopesTheServicePrincipalByQueryParameter() {
        CourseCohortProperties properties = new CourseCohortProperties(true,
                "/api/course/course-cohorts/{courseCohortId}", AUDIENCE, SCOPE);
        adapter = new HttpCourseCohortAdapter(RestClient.builder().baseUrl(wireMock.baseUrl()).build(), tokens,
                properties, cohortId -> ORGANIZATION);
        respond(200, "{\"status\":\"ACTIVE\"}");

        assertThat(adapter.isClosed(COHORT)).isFalse();
        wireMock.verify(1, getRequestedFor(urlEqualTo(PATH + "?organization_id=" + ORGANIZATION)));
    }

    @Test
    void requireOwnedBySendsTheCallerOrganizationAndAcceptsAnOwnedCohort() {
        respond(200, "{\"id\":\"" + COHORT + "\",\"status\":\"ACTIVE\"}");

        adapter.requireOwnedBy(COHORT, ORGANIZATION);

        wireMock.verify(1, getRequestedFor(urlEqualTo(PATH + "?organization_id=" + ORGANIZATION)));
    }

    @Test
    void requireOwnedByAnswersTheGenericNotFoundForAMissingOrForeignCohort() {
        respond(404, "{}");

        assertThatThrownBy(() -> adapter.requireOwnedBy(COHORT, ORGANIZATION))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException.class);
        assertThatThrownBy(() -> adapter.requireOwnedBy(" ", ORGANIZATION))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException.class);
        assertThatThrownBy(() -> adapter.requireOwnedBy(COHORT, null))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException.class);
    }

    @Test
    void requireOwnedByNeverAssumesTheCohortIsValidWhenCoursesFails() {
        respond(503, "{}");

        assertThatThrownBy(() -> adapter.requireOwnedBy(COHORT, ORGANIZATION))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException.class);
    }

    @Test
    void requireOwnedByRefreshesTheTokenOnceOnUnauthorized() {
        wireMock.stubFor(get(urlPathEqualTo(PATH)).inScenario("owned")
                .whenScenarioStateIs(Scenario.STARTED).willSetStateTo("refreshed")
                .willReturn(aResponse().withStatus(401)));
        wireMock.stubFor(get(urlPathEqualTo(PATH)).inScenario("owned")
                .whenScenarioStateIs("refreshed")
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"status\":\"ACTIVE\"}")));

        adapter.requireOwnedBy(COHORT, ORGANIZATION);

        verify(tokens).invalidate(AUDIENCE, SCOPE, ORGANIZATION);
        wireMock.verify(2, getRequestedFor(urlEqualTo(PATH + "?organization_id=" + ORGANIZATION)));
    }

    @Test
    void anActiveOrDraftCohortIsOpen() {
        respond(200, "{\"status\":\"ACTIVE\",\"calibration_status\":\"APPROVED\"}");
        assertThat(adapter.isClosed(COHORT)).isFalse();

        respond(200, "{\"status\":\"DRAFT\"}");
        assertThat(adapter.isClosed(COHORT)).isFalse();
    }

    @Test
    void aMissingOrDeactivatedCohortIsClosed() {
        respond(404, "{}");

        assertThat(adapter.isClosed(COHORT)).isTrue();
    }

    @Test
    void aRejectedScopeIsAnOutageNotAnOpenCourse() {
        respond(403, "{}");

        assertThatThrownBy(() -> adapter.isClosed(COHORT)).isInstanceOf(CourseCohortUnavailableException.class);
    }

    @Test
    void aServerFailureOrAnAnswerWithoutStatusIsAnOutage() {
        respond(500, "{}");
        assertThatThrownBy(() -> adapter.isClosed(COHORT)).isInstanceOf(CourseCohortUnavailableException.class);

        respond(200, "{}");
        assertThatThrownBy(() -> adapter.isClosed(COHORT)).isInstanceOf(CourseCohortUnavailableException.class);
    }

    @Test
    void anUnauthorizedAnswerRetriesOnceWithAFreshToken() {
        wireMock.stubFor(get(urlPathEqualTo(PATH)).inScenario("token").whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(401)).willSetStateTo("fresh"));
        wireMock.stubFor(get(urlPathEqualTo(PATH)).inScenario("token").whenScenarioStateIs("fresh")
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"status\":\"ARCHIVED\"}")));

        assertThat(adapter.isClosed(COHORT)).isTrue();
        verify(tokens).invalidate(AUDIENCE, SCOPE, ORGANIZATION);
    }

    @Test
    void aSecondUnauthorizedAnswerIsAnOutage() {
        respond(401, "{}");

        assertThatThrownBy(() -> adapter.isClosed(COHORT)).isInstanceOf(CourseCohortUnavailableException.class);
    }
}
