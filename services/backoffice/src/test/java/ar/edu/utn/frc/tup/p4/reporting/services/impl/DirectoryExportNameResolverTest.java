package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenException;
import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.reporting.configs.names.ExportNameClients;
import ar.edu.utn.frc.tup.p4.reporting.configs.names.ExportNamesProperties;
import ar.edu.utn.frc.tup.p4.reporting.configs.names.ExportNamesRestClientFactory;
import ar.edu.utn.frc.tup.p4.reporting.configs.t01.T01UsersClientProperties;
import ar.edu.utn.frc.tup.p4.reporting.configs.t02.T02ClientProperties;
import ar.edu.utn.frc.tup.p4.reporting.entities.CourseOrganization;
import ar.edu.utn.frc.tup.p4.reporting.repositories.CourseOrganizationRepository;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.http.Fault;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Tests of the export names adapter (#254) against a WireMock Gateway standing in for
 * users-service (T01) and course-service (T02): the names it reads, the batches, the
 * organization it sends, and that every failure leaves the neutral labels instead of
 * failing the export.
 */
@Tag("unit")
@DisplayName("DirectoryExportNameResolver")
class DirectoryExportNameResolverTest {

    private static final String USERS_AUDIENCE = "users-service";
    private static final String USERS_SCOPE = "users.directory.by-ids";
    private static final String COURSES_AUDIENCE = "course-service";
    private static final String COURSES_SCOPE = "course.cohorts.read";
    private static final String BY_IDS = "/api/users/by-ids";
    private static final String JSON = "application/json";

    private static final String ANA = "a1a1a1a1-1111-4111-8111-111111111111";
    private static final String BRUNO = "b2b2b2b2-2222-4222-8222-222222222222";
    private static final String CARLA = "c3c3c3c3-3333-4333-8333-333333333333";
    private static final String COURSE = "d4d4d4d4-4444-4444-8444-444444444444";
    private static final String OTHER_COURSE = "e5e5e5e5-5555-4555-8555-555555555555";

    private WireMockServer gateway;
    private ServiceTokenProvider tokenProvider;
    private CourseOrganizationRepository courseOrganizations;
    private ExportNamesProperties properties;

    @BeforeEach
    void setUp() {
        gateway = new WireMockServer(options().dynamicPort());
        gateway.start();
        tokenProvider = mock(ServiceTokenProvider.class);
        when(tokenProvider.tokenForOrganization(USERS_AUDIENCE, USERS_SCOPE, TestOrganizations.ORGANIZATION_ID)).thenReturn("tok-users");
        when(tokenProvider.tokenForOrganization(COURSES_AUDIENCE, COURSES_SCOPE, TestOrganizations.ORGANIZATION_ID))
                .thenReturn("tok-courses");
        courseOrganizations = mock(CourseOrganizationRepository.class);
        properties = new ExportNamesProperties();
    }

    @AfterEach
    void tearDown() {
        gateway.stop();
    }

    private DirectoryExportNameResolver newResolver() {
        T02ClientProperties t02 = new T02ClientProperties();
        t02.setRetryBackoffMs(0);
        ExportNameClients clients = ExportNamesRestClientFactory.create(RestClient::builder,
                gateway.baseUrl() + "/", new T01UsersClientProperties(), t02, tokenProvider);
        return new DirectoryExportNameResolver(clients, properties, courseOrganizations);
    }

    private static String userRow(String id, String firstNames, String lastNames) {
        return "{\"user_id\":\"" + id + "\",\"found\":true,\"first_names\":\"" + firstNames
                + "\",\"last_names\":\"" + lastNames + "\",\"role\":\"STUDENT\",\"account_status\":\"ACTIVE\"}";
    }

    private static String notFound(String id) {
        return "{\"user_id\":\"" + id + "\",\"found\":false}";
    }

    private void usersAnswer(String... rows) {
        gateway.stubFor(post(urlPathEqualTo(BY_IDS)).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", JSON).withBody("[" + String.join(",", rows) + "]")));
    }

    private void registered(String... courseIds) {
        List<CourseOrganization> owners = new ArrayList<>();
        for (String courseId : courseIds) {
            CourseOrganization owner = new CourseOrganization();
            owner.setCourseId(courseId);
            owner.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
            owners.add(owner);
        }
        when(courseOrganizations.findAllById(anyIterable())).thenReturn(owners);
    }

    private void cohortAnswer(String courseId, int status, String body) {
        gateway.stubFor(get(urlPathEqualTo("/api/course/course-cohorts/" + courseId))
                .willReturn(aResponse().withStatus(status).withHeader("Content-Type", JSON).withBody(body)));
    }

    // ------------------------------------------------------------------
    // Students and authors (users-service)
    // ------------------------------------------------------------------

    @Test
    @DisplayName("studentNames asks Users once, with the service token, and joins first and last names")
    void studentNames_knownUsers_returnsFullNames() {
        // GIVEN
        usersAnswer(userRow(ANA, "Ana", "Pérez"), userRow(BRUNO, " Bruno ", " Díaz "));

        // WHEN
        Map<String, String> names = newResolver().studentNames(List.of(ANA, BRUNO), TestOrganizations.ORGANIZATION_ID);

        // THEN
        assertThat(names).containsExactlyInAnyOrderEntriesOf(Map.of(ANA, "Ana Pérez", BRUNO, "Bruno Díaz"));
        gateway.verify(1, postRequestedFor(urlPathEqualTo(BY_IDS))
                .withQueryParam("organization_id", equalTo(TestOrganizations.ORGANIZATION_ID_VALUE))
                .withHeader("Authorization", equalTo("Bearer tok-users"))
                .withRequestBody(equalToJson("{\"user_ids\":[\"" + ANA + "\",\"" + BRUNO + "\"]}")));
    }

    @Test
    @DisplayName("studentNames keys every name by the id as the caller wrote it, letter case included")
    void studentNames_upperCaseId_isKeyedAsAsked() {
        // GIVEN
        String asked = ANA.toUpperCase(Locale.ROOT);
        usersAnswer(userRow(ANA, "Ana", "Pérez"));

        // WHEN
        Map<String, String> names = newResolver().studentNames(List.of(asked), TestOrganizations.ORGANIZATION_ID);

        // THEN
        assertThat(names).containsExactly(Map.entry(asked, "Ana Pérez"));
    }

    @Test
    @DisplayName("studentNames leaves out a user that does not exist or has no name")
    void studentNames_notFoundOrNameless_isLeftOut() {
        // GIVEN
        usersAnswer(userRow(ANA, "Ana", "Pérez"), notFound(BRUNO), userRow(CARLA, " ", ""));

        // WHEN
        Map<String, String> names = newResolver().studentNames(List.of(ANA, BRUNO, CARLA), TestOrganizations.ORGANIZATION_ID);

        // THEN
        assertThat(names).containsExactly(Map.entry(ANA, "Ana Pérez"));
    }

    @Test
    @DisplayName("studentNames sends the ids in batches no larger than the configured size")
    void studentNames_moreIdsThanTheBatch_splitsTheLookup() {
        // GIVEN
        properties.setUsersBatchSize(2);
        usersAnswer(userRow(ANA, "Ana", "Pérez"), userRow(BRUNO, "Bruno", "Díaz"), userRow(CARLA, "Carla", "Ruiz"));

        // WHEN
        Map<String, String> names = newResolver().studentNames(List.of(ANA, BRUNO, CARLA, ANA), TestOrganizations.ORGANIZATION_ID);

        // THEN two calls for three distinct ids, the second one with the third id only
        assertThat(names).hasSize(3);
        gateway.verify(2, postRequestedFor(urlPathEqualTo(BY_IDS)));
        gateway.verify(1, postRequestedFor(urlPathEqualTo(BY_IDS))
                .withRequestBody(equalToJson("{\"user_ids\":[\"" + CARLA + "\"]}")));
    }

    @Test
    @DisplayName("studentNames never sends an id that is not a canonical UUID, such as a legacy student code")
    void studentNames_nonUuidIds_areNotSent() {
        // GIVEN
        usersAnswer(userRow(ANA, "Ana", "Pérez"));
        List<String> ids = Arrays.asList("alu-42", null, "", "a1a1a1a1-1111-4111-8111", ANA);

        // WHEN
        Map<String, String> names = newResolver().studentNames(ids, TestOrganizations.ORGANIZATION_ID);

        // THEN
        assertThat(names).containsOnlyKeys(ANA);
        gateway.verify(1, postRequestedFor(urlPathEqualTo(BY_IDS))
                .withRequestBody(equalToJson("{\"user_ids\":[\"" + ANA + "\"]}")));
    }

    @Test
    @DisplayName("studentNames calls nobody for no ids, or for ids that are all unusable")
    void studentNames_nothingToAsk_callsNobody() {
        // GIVEN
        DirectoryExportNameResolver resolver = newResolver();

        // WHEN
        Map<String, String> none = resolver.studentNames(null, TestOrganizations.ORGANIZATION_ID);
        Map<String, String> empty = resolver.studentNames(List.of(), TestOrganizations.ORGANIZATION_ID);
        Map<String, String> legacy = resolver.studentNames(List.of("alu-1", "alu-2"), TestOrganizations.ORGANIZATION_ID);

        // THEN
        assertThat(none).isEmpty();
        assertThat(empty).isEmpty();
        assertThat(legacy).isEmpty();
        gateway.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    @DisplayName("studentNames asks nobody for an export without organization: the route needs one")
    void studentNames_noOrganization_callsNobody() {
        // GIVEN / WHEN
        Map<String, String> names = newResolver().studentNames(List.of(ANA), null);

        // THEN
        assertThat(names).isEmpty();
        gateway.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    @DisplayName("studentNames drops the token of the organization when Users answers 401")
    void studentNames_tokenRejected_invalidatesTheTokenOfThatOrganization() {
        // GIVEN
        gateway.stubFor(post(urlPathEqualTo(BY_IDS)).willReturn(aResponse().withStatus(HttpStatus.UNAUTHORIZED.value())));

        // WHEN
        Map<String, String> names = newResolver().studentNames(List.of(ANA), TestOrganizations.ORGANIZATION_ID);

        // THEN
        assertThat(names).isEmpty();
        verify(tokenProvider).invalidateForOrganization(USERS_AUDIENCE, USERS_SCOPE, TestOrganizations.ORGANIZATION_ID);
    }

    @ParameterizedTest(name = "Users answering {0} leaves the neutral labels")
    @ValueSource(ints = {400, 403, 404, 500, 503})
    @DisplayName("studentNames answers no names, without failing, when Users rejects or fails the lookup")
    void studentNames_usersFails_returnsNoNames(int status) {
        // GIVEN
        gateway.stubFor(post(urlPathEqualTo(BY_IDS)).willReturn(aResponse().withStatus(status)
                .withHeader("Content-Type", "application/problem+json").withBody("{\"type\":\"access-denied\"}")));

        // WHEN
        Map<String, String> names = newResolver().studentNames(List.of(ANA), TestOrganizations.ORGANIZATION_ID);

        // THEN
        assertThat(names).isEmpty();
    }

    @Test
    @DisplayName("studentNames stops after a failed batch: the next ones would fail the same way")
    void studentNames_failedBatch_doesNotAskTheNextOnes() {
        // GIVEN
        properties.setUsersBatchSize(1);
        gateway.stubFor(post(urlPathEqualTo(BY_IDS)).willReturn(aResponse().withStatus(HttpStatus.FORBIDDEN.value())));

        // WHEN
        Map<String, String> names = newResolver().studentNames(List.of(ANA, BRUNO, CARLA), TestOrganizations.ORGANIZATION_ID);

        // THEN
        assertThat(names).isEmpty();
        gateway.verify(1, postRequestedFor(urlPathEqualTo(BY_IDS)));
    }

    @Test
    @DisplayName("studentNames never retries the batch lookup, a POST, on a dropped connection")
    void studentNames_droppedConnection_returnsNoNamesWithoutRetrying() {
        // GIVEN
        gateway.stubFor(post(urlPathEqualTo(BY_IDS)).willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));

        // WHEN
        Map<String, String> names = newResolver().studentNames(List.of(ANA), TestOrganizations.ORGANIZATION_ID);

        // THEN
        assertThat(names).isEmpty();
        gateway.verify(1, postRequestedFor(urlPathEqualTo(BY_IDS)));
    }

    @Test
    @DisplayName("studentNames answers no names, and calls nobody, when there is no service token")
    void studentNames_noToken_returnsNoNames() {
        // GIVEN
        when(tokenProvider.tokenForOrganization(USERS_AUDIENCE, USERS_SCOPE, TestOrganizations.ORGANIZATION_ID))
                .thenThrow(new ServiceTokenException(HttpStatus.BAD_GATEWAY, "no token", null));

        // WHEN
        Map<String, String> names = newResolver().studentNames(List.of(ANA), TestOrganizations.ORGANIZATION_ID);

        // THEN
        assertThat(names).isEmpty();
        gateway.verify(0, anyRequestedFor(anyUrl()));
    }

    // ------------------------------------------------------------------
    // Courses (course-service)
    // ------------------------------------------------------------------

    @Test
    @DisplayName("courseNames asks Courses for each registered course, with its organization and the service token")
    void courseNames_registeredCourses_readTheirNames() {
        // GIVEN
        registered(COURSE, OTHER_COURSE);
        cohortAnswer(COURSE, 200, "{\"id\":\"" + COURSE + "\",\"course_base_name\":\" Programación IV \"}");
        cohortAnswer(OTHER_COURSE, 200, "{\"id\":\"" + OTHER_COURSE + "\",\"course_base_name\":\"Bases de Datos\"}");

        // WHEN
        Map<String, String> names = newResolver().courseNames(List.of(COURSE, OTHER_COURSE));

        // THEN
        assertThat(names).containsExactlyInAnyOrderEntriesOf(
                Map.of(COURSE, "Programación IV", OTHER_COURSE, "Bases de Datos"));
        gateway.verify(1, getRequestedFor(urlPathEqualTo("/api/course/course-cohorts/" + COURSE))
                .withQueryParam("organization_id", equalTo(TestOrganizations.ORGANIZATION_ID_VALUE))
                .withHeader("Authorization", equalTo("Bearer tok-courses")));
    }

    @Test
    @DisplayName("courseNames does not ask for a course without a registered organization")
    void courseNames_unregisteredCourse_isNotAsked() {
        // GIVEN
        when(courseOrganizations.findAllById(anyIterable())).thenReturn(List.of());

        // WHEN
        Map<String, String> names = newResolver().courseNames(List.of(COURSE));

        // THEN
        assertThat(names).isEmpty();
        gateway.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    @DisplayName("courseNames never looks up an id that is not a canonical UUID, like the platform marker ALL")
    void courseNames_nonUuidIds_areNotLookedUp() {
        // GIVEN
        DirectoryExportNameResolver resolver = newResolver();

        // WHEN
        Map<String, String> names = resolver.courseNames(Arrays.asList("ALL", "COH-2026-2W2", null));

        // THEN
        assertThat(names).isEmpty();
        verify(courseOrganizations, never()).findAllById(anyIterable());
        gateway.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    @DisplayName("courseNames skips a course Courses does not know and keeps asking for the others")
    void courseNames_missingCohort_keepsAskingTheNextOnes() {
        // GIVEN
        registered(COURSE, OTHER_COURSE);
        cohortAnswer(COURSE, 404, "{\"type\":\"not-found\"}");
        cohortAnswer(OTHER_COURSE, 200, "{\"course_base_name\":\"Bases de Datos\"}");

        // WHEN
        Map<String, String> names = newResolver().courseNames(List.of(COURSE, OTHER_COURSE));

        // THEN
        assertThat(names).containsExactly(Map.entry(OTHER_COURSE, "Bases de Datos"));
    }

    @Test
    @DisplayName("courseNames stops at a 403: the missing scope would reject every course")
    void courseNames_forbidden_stopsAsking() {
        // GIVEN
        registered(COURSE, OTHER_COURSE);
        cohortAnswer(COURSE, 403, "{\"type\":\"access-denied\"}");
        cohortAnswer(OTHER_COURSE, 403, "{\"type\":\"access-denied\"}");

        // WHEN
        Map<String, String> names = newResolver().courseNames(List.of(COURSE, OTHER_COURSE));

        // THEN
        assertThat(names).isEmpty();
        gateway.verify(1, getRequestedFor(anyUrl()));
    }

    @Test
    @DisplayName("courseNames leaves out a cohort without a course name")
    void courseNames_blankName_isLeftOut() {
        // GIVEN
        registered(COURSE);
        cohortAnswer(COURSE, 200, "{\"id\":\"" + COURSE + "\",\"course_base_name\":\"  \"}");

        // WHEN
        Map<String, String> names = newResolver().courseNames(List.of(COURSE));

        // THEN
        assertThat(names).isEmpty();
    }

    @Test
    @DisplayName("courseNames answers no names when Courses is down, after retrying the read")
    void courseNames_coursesUnavailable_returnsNoNames() {
        // GIVEN
        registered(COURSE);
        cohortAnswer(COURSE, 503, "");

        // WHEN
        Map<String, String> names = newResolver().courseNames(List.of(COURSE));

        // THEN the read is a GET, so it is retried once (max-read-attempts 2)
        assertThat(names).isEmpty();
        gateway.verify(2, getRequestedFor(anyUrl()));
    }

    @Test
    @DisplayName("courseName reads one course and answers empty for a null one")
    void courseName_oneCourse_readsItsName() {
        // GIVEN
        registered(COURSE);
        cohortAnswer(COURSE, 200, "{\"course_base_name\":\"Programación IV\"}");
        DirectoryExportNameResolver resolver = newResolver();

        // WHEN
        Optional<String> name = resolver.courseName(COURSE);
        Optional<String> none = resolver.courseName(null);

        // THEN
        assertThat(name).contains("Programación IV");
        assertThat(none).isEmpty();
    }

    @Test
    @DisplayName("courseName with explicit organization reads without course_organization row")
    void courseName_explicitOrganization_skipsRegistrationLookup() {
        // GIVEN
        cohortAnswer(COURSE, 200, "{\"course_base_name\":\"Programación IV\"}");
        DirectoryExportNameResolver resolver = newResolver();

        // WHEN
        Optional<String> name = resolver.courseName(COURSE, TestOrganizations.ORGANIZATION_ID);
        Optional<String> missingOrg = resolver.courseName(COURSE, null);
        Optional<String> missingCourse = resolver.courseName(null, TestOrganizations.ORGANIZATION_ID);

        // THEN
        assertThat(name).contains("Programación IV");
        assertThat(missingOrg).isEmpty();
        assertThat(missingCourse).isEmpty();
        verify(courseOrganizations, never()).findAllById(anyIterable());
    }

    @Test
    @DisplayName("courseNames answers no names, and calls nobody, when there is no service token")
    void courseNames_noToken_returnsNoNames() {
        // GIVEN
        registered(COURSE);
        when(tokenProvider.tokenForOrganization(anyString(), anyString(), any()))
                .thenThrow(new ServiceTokenException(HttpStatus.BAD_GATEWAY, "no token", null));

        // WHEN
        Map<String, String> names = newResolver().courseNames(List.of(COURSE));

        // THEN
        assertThat(names).isEmpty();
        gateway.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    @DisplayName("Two ids that only differ in letter case are asked once")
    void studentNames_sameIdInTwoCases_isAskedOnce() {
        // GIVEN
        usersAnswer(userRow(ANA, "Ana", "Pérez"));
        UUID ana = UUID.fromString(ANA);

        // WHEN
        Map<String, String> names = newResolver().studentNames(List.of(ana.toString(), ANA.toUpperCase(Locale.ROOT)),
                TestOrganizations.ORGANIZATION_ID);

        // THEN
        assertThat(names).containsExactly(Map.entry(ANA, "Ana Pérez"));
        gateway.verify(1, postRequestedFor(urlPathEqualTo(BY_IDS))
                .withRequestBody(equalToJson("{\"user_ids\":[\"" + ANA + "\"]}")));
    }
}
