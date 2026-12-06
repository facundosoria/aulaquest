package ar.edu.utn.frc.tup.p4.shared.integration.courses;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.shared.error.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.error.ServiceTokenUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.GatewayCourseAccessClient;
import java.net.SocketTimeoutException;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** Contract tests for course access through the Gateway. */
@ExtendWith(MockitoExtension.class)
class GatewayCourseAccessClientTest {

    private static final String STUDENT_PATH = "/courses/student-access";
    private static final String COHORT_PATH = "/api/course/course-cohorts/{courseCohortId}/configuration";
    private static final UUID PROFESSOR_ID = UUID.randomUUID();
    private static final UUID COURSE_ID = UUID.randomUUID();

    @Mock
    private GatewayServiceTokenProvider tokenProvider;

    private RestClient restClient;
    private MockRestServiceServer server;
    private GatewayCourseAccessClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway");
        server = MockRestServiceServer.bindTo(builder).build();
        restClient = builder.build();
        client = new GatewayCourseAccessClient(restClient, tokenProvider, STUDENT_PATH,
                "course-service", "course.teaching-membership.read", "course.enrollment.read", cohortEnvironment());
    }

    @ParameterizedTest
    @CsvSource({"true,true,true", "true,false,false", "false,false,false"})
    void shouldReadCourseGitConfigurationWithOrganizationAndScope(boolean configured, boolean enabled, boolean expected) {
        when(tokenProvider.tokenFor("course-service", "course.git-config.read", TestOrganizations.TEST_ORGANIZATION))
                .thenReturn("service-token");
        server.expect(requestTo(gitConfigUrl()))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer service-token"))
                .andRespond(withSuccess("{\"configured\":" + configured + ",\"enabled\":" + enabled + ",\"provider\":\"github\"}",
                        MediaType.APPLICATION_JSON));
        assertEquals(expected, client.hasGitOrganization(COURSE_ID, TestOrganizations.TEST_ORGANIZATION));
        server.verify();
    }

    @Test
    void shouldTreatCourseGitConflictAsMissingConfiguration() {
        prepareGitToken();
        server.expect(requestTo(gitConfigUrl())).andRespond(withStatus(HttpStatus.CONFLICT));
        assertFalse(client.hasGitOrganization(COURSE_ID, TestOrganizations.TEST_ORGANIZATION));
        server.verify();
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"configured\":true}", "{\"enabled\":null}", "invalid"})
    void shouldFailClosedOnInvalidCourseGitResponse(String response) {
        prepareGitToken();
        server.expect(requestTo(gitConfigUrl())).andRespond(withSuccess(response, MediaType.APPLICATION_JSON));
        assertThrows(CourseServiceUnavailableException.class,
                () -> client.hasGitOrganization(COURSE_ID, TestOrganizations.TEST_ORGANIZATION));
        server.verify();
    }

    private void prepareGitToken() {
        when(tokenProvider.tokenFor("course-service", "course.git-config.read", TestOrganizations.TEST_ORGANIZATION))
                .thenReturn("service-token");
    }

    private String gitConfigUrl() {
        return "http://gateway/api/course/course-cohorts/" + COURSE_ID + "/git?organization_id="
                + TestOrganizations.TEST_ORGANIZATION;
    }

    private static MockEnvironment cohortEnvironment() {
        return new MockEnvironment()
                .withProperty("app.courses.cohort-parameters-path", COHORT_PATH)
                .withProperty("app.courses.parameters-scope", "course.parameters.read");
    }

    @ParameterizedTest
    @CsvSource({
        "PROFESSOR,true,true",
        "PROFESSOR_READ_ONLY,true,true",
        "PROFESSOR,false,false",
        "PROFESSOR_READ_ONLY,false,false",
        "STUDENT,true,false",
        "GESTOR,true,true",
        ",false,false"
    })
    void shouldUseFixedTeachingMembershipRouteAndRequireActiveProfessorRole(
            String role, boolean active, boolean expected) {
        prepareToken();
        server.expect(requestTo(membershipUrl()))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer service-token"))
                .andExpect(content().string(""))
                .andRespond(withSuccess(teachingMembershipResponse(COURSE_ID, PROFESSOR_ID, role, active),
                        MediaType.APPLICATION_JSON));

        assertEquals(expected, client.belongsToProfessor(PROFESSOR_ID, COURSE_ID, TestOrganizations.TEST_ORGANIZATION));
        server.verify();
    }

    @Test
    void shouldFailClosedWhenMembershipResponseIsMissing() {
        prepareToken();
        server.expect(requestTo(membershipUrl())).andRespond(withSuccess());

        assertThrows(CourseServiceUnavailableException.class,
                () -> client.belongsToProfessor(PROFESSOR_ID, COURSE_ID, TestOrganizations.TEST_ORGANIZATION));
        server.verify();
    }

    @Test
    void shouldReturnFalseWhenTeachingAssignmentIsNotFound() {
        prepareToken();
        server.expect(requestTo(membershipUrl())).andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertFalse(client.belongsToProfessor(PROFESSOR_ID, COURSE_ID, TestOrganizations.TEST_ORGANIZATION));
        server.verify();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldFailClosedWhenTeachingAssignmentBelongsToDifferentContext(boolean differentCourse) {
        prepareToken();
        UUID responseCourse = differentCourse ? UUID.randomUUID() : COURSE_ID;
        UUID responseUser = differentCourse ? PROFESSOR_ID : UUID.randomUUID();
        server.expect(requestTo(membershipUrl()))
                .andRespond(withSuccess(teachingMembershipResponse(responseCourse, responseUser, "PROFESSOR", true),
                        MediaType.APPLICATION_JSON));

        assertThrows(CourseServiceUnavailableException.class,
                () -> client.belongsToProfessor(PROFESSOR_ID, COURSE_ID, TestOrganizations.TEST_ORGANIZATION));
        server.verify();
    }

    @ParameterizedTest
    @ValueSource(ints = {401, 403, 503})
    void shouldMapMembershipHttpFailureToUnavailable(int status) {
        prepareToken();
        server.expect(requestTo(membershipUrl())).andRespond(withStatus(HttpStatus.valueOf(status)));

        assertThrows(CourseServiceUnavailableException.class,
                () -> client.belongsToProfessor(PROFESSOR_ID, COURSE_ID, TestOrganizations.TEST_ORGANIZATION));
        server.verify();
    }

    @ParameterizedTest
    @CsvSource({
        "PROFESSOR,true,true",
        "PROFESSOR,false,false",
        "PROFESSOR_READ_ONLY,true,false",
        "GESTOR,true,true",
        "GESTOR,false,false",
        "STUDENT,true,false",
        ",true,false"
    })
    void shouldGrantCohortEditingToActiveProfessorsAndManagers(String role, boolean active, boolean expected) {
        prepareToken();
        server.expect(requestTo(membershipUrl()))
                .andRespond(withSuccess(teachingMembershipResponse(COURSE_ID, PROFESSOR_ID, role, active),
                        MediaType.APPLICATION_JSON));

        assertEquals(expected, client.isEditorOf(PROFESSOR_ID, COURSE_ID, TestOrganizations.TEST_ORGANIZATION));
        server.verify();
    }

    @Test
    void shouldDenyCohortEditingWhenTheUserHasNoAssignment() {
        prepareToken();
        server.expect(requestTo(membershipUrl())).andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertFalse(client.isEditorOf(PROFESSOR_ID, COURSE_ID, TestOrganizations.TEST_ORGANIZATION));
        server.verify();
    }

    @ParameterizedTest
    @ValueSource(ints = {401, 403, 503})
    void shouldFailClosedWhenCohortEditingLookupFails(int status) {
        prepareToken();
        server.expect(requestTo(membershipUrl())).andRespond(withStatus(HttpStatus.valueOf(status)));

        assertThrows(CourseServiceUnavailableException.class,
                () -> client.isEditorOf(PROFESSOR_ID, COURSE_ID, TestOrganizations.TEST_ORGANIZATION));
        server.verify();
    }

    @Test
    void shouldFailClosedWhenCohortEditingLookupTimesOut() {
        prepareToken();
        server.expect(requestTo(membershipUrl())).andRespond(withException(new SocketTimeoutException("read timed out")));

        assertThrows(CourseServiceUnavailableException.class,
                () -> client.isEditorOf(PROFESSOR_ID, COURSE_ID, TestOrganizations.TEST_ORGANIZATION));
        server.verify();
    }

    @Test
    void shouldExposeTheRoleOfAnActiveAssignmentOnly() {
        prepareToken();
        server.expect(requestTo(membershipUrl()))
                .andRespond(withSuccess(teachingMembershipResponse(COURSE_ID, PROFESSOR_ID, "GESTOR", true),
                        MediaType.APPLICATION_JSON));
        assertEquals(Optional.of("GESTOR"),
                client.activeTeachingRole(PROFESSOR_ID, COURSE_ID, TestOrganizations.TEST_ORGANIZATION));
        server.verify();

        server.reset();
        prepareToken();
        server.expect(requestTo(membershipUrl()))
                .andRespond(withSuccess(teachingMembershipResponse(COURSE_ID, PROFESSOR_ID, "PROFESSOR", false),
                        MediaType.APPLICATION_JSON));
        assertEquals(Optional.empty(),
                client.activeTeachingRole(PROFESSOR_ID, COURSE_ID, TestOrganizations.TEST_ORGANIZATION));
        server.verify();
    }

    @Test
    void shouldMapServiceTokenFailureToUnavailable() {
        when(tokenProvider.tokenFor("course-service", "course.teaching-membership.read",
                TestOrganizations.TEST_ORGANIZATION))
                .thenThrow(new ServiceTokenUnavailableException("token unavailable"));

        assertThrows(CourseServiceUnavailableException.class,
                () -> client.belongsToProfessor(PROFESSOR_ID, COURSE_ID, TestOrganizations.TEST_ORGANIZATION));
        server.verify();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldKeepStudentRouteAndContract(boolean assigned) {
        prepareStudentToken();
        server.expect(requestTo("http://gateway" + STUDENT_PATH + "?organization_id=" + TestOrganizations.TEST_ORGANIZATION_ID))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer service-token"))
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(content().json("{\"student_id\":\"" + PROFESSOR_ID
                        + "\",\"course_id\":\"" + COURSE_ID + "\"}"))
                .andRespond(withSuccess("{\"assigned\":" + assigned + "}", MediaType.APPLICATION_JSON));

        assertEquals(assigned, client.belongsToStudent(PROFESSOR_ID, COURSE_ID, TestOrganizations.TEST_ORGANIZATION));
        server.verify();
    }

    @Test
    void shouldFailClosedWhenStudentRouteIsMissing() {
        client = new GatewayCourseAccessClient(restClient, tokenProvider, "",
                "course-service", "course.teaching-membership.read", "course.enrollment.read", cohortEnvironment());

        assertThrows(CourseServiceUnavailableException.class,
                () -> client.belongsToStudent(PROFESSOR_ID, COURSE_ID, TestOrganizations.TEST_ORGANIZATION));
        server.verify();
    }

    @Test
    void shouldFailClosedWhenStudentResponseIsMissing() {
        prepareStudentToken();
        server.expect(requestTo("http://gateway" + STUDENT_PATH + "?organization_id=" + TestOrganizations.TEST_ORGANIZATION_ID)).andRespond(withSuccess());

        assertThrows(CourseServiceUnavailableException.class,
                () -> client.belongsToStudent(PROFESSOR_ID, COURSE_ID, TestOrganizations.TEST_ORGANIZATION));
        server.verify();
    }

    @Test
    void shouldMapStudentUpstreamFailureToUnavailable() {
        prepareStudentToken();
        server.expect(requestTo("http://gateway" + STUDENT_PATH + "?organization_id=" + TestOrganizations.TEST_ORGANIZATION_ID))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        assertThrows(CourseServiceUnavailableException.class,
                () -> client.belongsToStudent(PROFESSOR_ID, COURSE_ID, TestOrganizations.TEST_ORGANIZATION));
        server.verify();
    }

    @Test
    void shouldFindTheCohortInsideTheRequestedOrganization() {
        prepareCohortToken();
        server.expect(requestTo(cohortUrl()))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer service-token"))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        assertTrue(client.belongsToOrganization(COURSE_ID, TestOrganizations.TEST_ORGANIZATION));
        server.verify();
    }

    @Test
    void shouldReturnFalseWhenTheCohortIsNotInTheOrganization() {
        prepareCohortToken();
        server.expect(requestTo(cohortUrl())).andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertFalse(client.belongsToOrganization(COURSE_ID, TestOrganizations.TEST_ORGANIZATION));
        server.verify();
    }

    @ParameterizedTest
    @ValueSource(ints = {401, 403, 503})
    void shouldMapCohortLookupFailureToUnavailable(int status) {
        prepareCohortToken();
        server.expect(requestTo(cohortUrl())).andRespond(withStatus(HttpStatus.valueOf(status)));

        assertThrows(CourseServiceUnavailableException.class,
                () -> client.belongsToOrganization(COURSE_ID, TestOrganizations.TEST_ORGANIZATION));
        server.verify();
    }

    @Test
    void shouldFailClosedWhenCohortOrGitPathsLackCourseCohortPlaceholder() {
        MockEnvironment invalidPaths = new MockEnvironment()
                .withProperty("app.courses.cohort-parameters-path", "/api/course/invalid")
                .withProperty("app.courses.git-config-path", "/api/course/git-invalid");
        GatewayCourseAccessClient misconfigured = new GatewayCourseAccessClient(restClient, tokenProvider,
                STUDENT_PATH, "course-service", "course.teaching-membership.read",
                "course.enrollment.read", invalidPaths);

        assertThrows(CourseServiceUnavailableException.class,
                () -> misconfigured.belongsToOrganization(COURSE_ID, TestOrganizations.TEST_ORGANIZATION));
        assertThrows(CourseServiceUnavailableException.class,
                () -> misconfigured.hasGitOrganization(COURSE_ID, TestOrganizations.TEST_ORGANIZATION));
    }

    // Characterizes current behavior: a null organization still emits an empty organization_id
    // query parameter. Courses must treat it as absent; changing that belongs to the client owner.
    @Test
    void shouldUseUnscopedTokenWhenTeachingMembershipOrganizationIsNull() {
        when(tokenProvider.tokenFor("course-service", "course.teaching-membership.read"))
                .thenReturn("unscoped-token");
        server.expect(requestTo("http://gateway/api/course/course-cohorts/" + COURSE_ID
                        + "/teaching-memberships/" + PROFESSOR_ID + "?organization_id"))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer unscoped-token"))
                .andRespond(withSuccess(teachingMembershipResponse(COURSE_ID, PROFESSOR_ID, "PROFESSOR", true),
                        MediaType.APPLICATION_JSON));

        assertTrue(client.belongsToProfessor(PROFESSOR_ID, COURSE_ID, null));
        server.verify();
    }

    @Test
    void courseAccessClientDefaultMethodsThrowUnsupportedOperation() {
        CourseAccessClient minimal = (professorId, courseId, organizationId) -> true;

        assertThrows(UnsupportedOperationException.class,
                () -> minimal.isEditorOf(PROFESSOR_ID, COURSE_ID, TestOrganizations.TEST_ORGANIZATION));
        assertThrows(UnsupportedOperationException.class,
                () -> minimal.activeTeachingRole(PROFESSOR_ID, COURSE_ID, TestOrganizations.TEST_ORGANIZATION));
        assertThrows(UnsupportedOperationException.class,
                () -> minimal.belongsToStudent(PROFESSOR_ID, COURSE_ID, TestOrganizations.TEST_ORGANIZATION));
        assertThrows(UnsupportedOperationException.class,
                () -> minimal.belongsToOrganization(COURSE_ID, TestOrganizations.TEST_ORGANIZATION));
        assertThrows(UnsupportedOperationException.class,
                () -> minimal.hasGitOrganization(COURSE_ID, TestOrganizations.TEST_ORGANIZATION));
    }

    private void prepareCohortToken() {
        when(tokenProvider.tokenFor("course-service", "course.parameters.read", TestOrganizations.TEST_ORGANIZATION))
                .thenReturn("service-token");
    }

    private String cohortUrl() {
        return "http://gateway/api/course/course-cohorts/" + COURSE_ID + "/configuration?organization_id="
                + TestOrganizations.TEST_ORGANIZATION_ID;
    }

    private void prepareToken() {
        when(tokenProvider.tokenFor("course-service", "course.teaching-membership.read",
                TestOrganizations.TEST_ORGANIZATION))
                .thenReturn("service-token");
    }

    private void prepareStudentToken() {
        when(tokenProvider.tokenFor("course-service", "course.enrollment.read", TestOrganizations.TEST_ORGANIZATION))
                .thenReturn("service-token");
    }

    private String membershipUrl() {
        return "http://gateway/api/course/course-cohorts/" + COURSE_ID + "/teaching-memberships/" + PROFESSOR_ID
                + "?organization_id=" + TestOrganizations.TEST_ORGANIZATION_ID;
    }

    private String teachingMembershipResponse(UUID courseId, UUID userId, String role, boolean active) {
        String roleJson = role == null ? "null" : "\"" + role + "\"";
        return "{\"course_cohort_id\":\"" + courseId + "\",\"user_id\":\"" + userId
                + "\",\"active\":" + active + ",\"role\":" + roleJson + "}";
    }
}
