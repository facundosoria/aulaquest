package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.clients.CourseCallOrganization;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.support.TokenStubs;
import ar.edu.utn.frc.tup.p4.configs.CourseClientProperties;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.models.CohortMembership;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Clock;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Wire contract of every Cursos call with the caller organization (D2.1, D2.3 of XORG-M2M): a service principal
 * asserts its organization to Cursos with the {@code organization_id} query parameter, never with a header, and only
 * from the Gateway {@code X-Organization-Id} header or an organization the caller names explicitly (the cohort
 * students listing). Without either the parameter is absent, so Cursos stays fail-closed.
 */
class CourseCohortOrganizationHttpTest {

    private static final String AUDIENCE = "course-service";
    private static final String SCOPE = "course.enrollment.read";
    private static final String STUB_TOKEN = "stub-token";
    private static final String JSON = "application/json";
    private static final int NOT_FOUND = 404;
    private static final String MEMBERSHIP_PATH = "/api/course/course-cohorts/C1/membership";
    private static final String PARTICIPANTS_PATH = "/api/course/course-cohorts/C1/participants";

    @RegisterExtension
    final FakeCursosServer fake = new FakeCursosServer();

    private final ServiceTokenProvider provider = mock(ServiceTokenProvider.class);

    @AfterEach
    void clearRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    private CourseCohortClient client() {
        when(TokenStubs.token(provider, AUDIENCE, SCOPE)).thenReturn(STUB_TOKEN);
        ServiceTokenBearerInterceptor tokenInterceptor =
                new ServiceTokenBearerInterceptor(provider, AUDIENCE, SCOPE);
        RestClient gatewayClient = RestClient.builder().baseUrl(fake.baseUrl()).build();
        CourseClientProperties properties = new CourseClientProperties();
        return new GatewayCourseCohortClient(gatewayClient, tokenInterceptor, properties,
                new CohortRosterCache(properties, Clock.systemUTC()));
    }

    private void answerEveryRoute() {
        fake.respondWith(request -> {
            if (request.path().endsWith("/membership")) {
                return "{\"role\":\"STUDENT\"}";
            }
            if (request.path().endsWith("/participants")) {
                return "{\"content\":[],\"page\":0,\"size\":100,\"total_elements\":0,\"total_pages\":0}";
            }
            if (request.path().equals("/api/course/enrollments")) {
                return "[]";
            }
            if (request.path().equals("/api/course/course-cohorts")) {
                return "{\"content\":[],\"page\":0,\"size\":50,\"total_elements\":0,\"total_pages\":0}";
            }
            return "{\"id\":\"C1\",\"status\":\"ACTIVE\",\"end_date\":\"2026-12-31\"}";
        });
    }

    private void callEveryRoute(CourseCohortClient client) {
        client.findMembership("C1", "U1");
        client.findCohortEndDate("C1");
        client.listStudentEnrollments("S1");
        client.listProfessorCohorts("P1");
        client.listCohortStudents(TestOrganizations.ORG_A, "C1");
    }

    private static void withOrganizationHeader(String value) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        if (value != null) {
            request.addHeader(IdentityHeaders.ORGANIZATION_ID, value);
        }
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    @Test
    @DisplayName("Given a caller organization, every Cursos call sends organization_id in the query string")
    void everyCall_withCallerOrganization_sendsTheQueryParam() {
        answerEveryRoute();
        withOrganizationHeader(TestOrganizations.ORG_A.toString());

        callEveryRoute(client());

        List<FakeCursosServer.CapturedRequest> requests = fake.requests();
        assertThat(requests).hasSize(5).allSatisfy(request ->
                assertThat(request.query()).contains("organization_id=" + TestOrganizations.ORG_A));
    }

    @Test
    @DisplayName("Given no caller organization, every Cursos call omits organization_id and never invents one")
    void everyCall_withoutCallerOrganization_omitsTheQueryParam() {
        answerEveryRoute();
        withOrganizationHeader(null);

        callEveryRoute(client());

        List<FakeCursosServer.CapturedRequest> requests = fake.requests();
        assertThat(requests).hasSize(5);
        assertThat(requests).filteredOn(request -> !PARTICIPANTS_PATH.equals(request.path()))
                .hasSize(4).allSatisfy(request ->
                        assertThat(request.query() == null ? "" : request.query())
                                .doesNotContain("organization_id"));
    }

    @Test
    @DisplayName("Given a blank caller organization, every Cursos call omits organization_id")
    void everyCall_withBlankCallerOrganization_omitsTheQueryParam() {
        answerEveryRoute();
        withOrganizationHeader("   ");

        callEveryRoute(client());

        assertThat(fake.requests()).filteredOn(request -> !PARTICIPANTS_PATH.equals(request.path()))
                .hasSize(4).allSatisfy(request ->
                        assertThat(request.query() == null ? "" : request.query())
                                .doesNotContain("organization_id"));
    }

    @Test
    @DisplayName("Given no request, the cohort students listing sends the given organization, only for that call")
    void cohortStudents_withoutRequest_sendsTheGivenOrganization() {
        answerEveryRoute();
        CourseCohortClient client = client();

        client.listCohortStudents(TestOrganizations.ORG_B, "C1");
        client.findMembership("C1", "U1");

        List<FakeCursosServer.CapturedRequest> requests = fake.requests();
        assertThat(requests).hasSize(2);
        assertThat(requests.get(0).path()).isEqualTo(PARTICIPANTS_PATH);
        assertThat(requests.get(0).query()).contains("organization_id=" + TestOrganizations.ORG_B);
        assertThat(requests.get(1).query()).doesNotContain("organization_id");
    }

    @Test
    @DisplayName("Given no request, a call run as an organization sends it, and the binding does not outlive the call")
    void everyCall_runAsAnOrganization_sendsTheQueryParamOnlyInsideTheBinding() {
        answerEveryRoute();
        CourseCohortClient client = client();

        CourseCallOrganization.runAs(TestOrganizations.ORG_B, () -> client.findMembership("C1", "U1"));
        client.findMembership("C1", "U2");

        List<FakeCursosServer.CapturedRequest> requests = fake.requests();
        assertThat(requests).hasSize(2);
        assertThat(requests.get(0).query()).contains("organization_id=" + TestOrganizations.ORG_B);
        assertThat(requests.get(1).query()).doesNotContain("organization_id");
    }

    @Test
    @DisplayName("Given a membership call without organization, a 404 of Cursos grants nothing: it is fail-closed")
    void membership_withoutOrganization_keepsTheCursos404AsNoMembership() {
        fake.respond(NOT_FOUND, JSON, "{\"status\":404,\"code\":\"NOT_FOUND\"}");
        withOrganizationHeader(null);

        CohortMembership membership = client().findMembership("C1", "U1");

        assertThat(membership).isEqualTo(CohortMembership.none());
        assertThat(fake.requests()).singleElement().satisfies(request -> {
            assertThat(request.path()).isEqualTo(MEMBERSHIP_PATH);
            assertThat(request.query()).isEqualTo("user_id=U1");
        });
    }
}
