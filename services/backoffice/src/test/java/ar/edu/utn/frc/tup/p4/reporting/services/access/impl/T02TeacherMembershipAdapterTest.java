package ar.edu.utn.frc.tup.p4.reporting.services.access.impl;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenException;
import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.reporting.configs.t02.T02ClientProperties;
import ar.edu.utn.frc.tup.p4.reporting.configs.t02.T02RestClientFactory;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Tests of the teacher membership adapter against a WireMock Gateway standing in for
 * course-service (T02): who counts as teaching staff, every way the answer can be
 * a "no", and that nothing but a canonical UUID ever reaches the URL.
 */
@Tag("unit")
@DisplayName("T02TeacherMembershipAdapter")
class T02TeacherMembershipAdapterTest {

    private static final String AUDIENCE = "course-service";
    private static final String SCOPE = "course.teaching-membership.read";
    private static final String COURSE_ID = "11111111-1111-4111-8111-111111111111";
    private static final String TEACHER_ID = "22222222-2222-4222-8222-222222222222";
    private static final String JSON = "application/json";

    private static final String ORGANIZATION = TestOrganizations.ORGANIZATION_ID_VALUE;

    private WireMockServer gateway;
    private ServiceTokenProvider tokenProvider;
    private T02ClientProperties properties;
    private ListAppender<ILoggingEvent> logs;
    private Logger adapterLogger;
    private Level previousLevel;

    @BeforeEach
    void setUp() {
        gateway = new WireMockServer(options().dynamicPort());
        gateway.start();
        tokenProvider = mock(ServiceTokenProvider.class);
        // The membership call asserts the organization of the request (the Gateway tenant route requires it).
        when(tokenProvider.tokenForOrganization(AUDIENCE, SCOPE, UUID.fromString(ORGANIZATION)))
                .thenReturn("tok-1");
        properties = new T02ClientProperties();
        properties.setRetryBackoffMs(0);
        adapterLogger = (Logger) LoggerFactory.getLogger(T02TeacherMembershipAdapter.class);
        previousLevel = adapterLogger.getLevel();
        adapterLogger.setLevel(Level.ALL);
        logs = new ListAppender<>();
        logs.start();
        adapterLogger.addAppender(logs);
    }

    @AfterEach
    void tearDown() {
        adapterLogger.detachAppender(logs);
        adapterLogger.setLevel(previousLevel);
        gateway.stop();
    }

    private T02TeacherMembershipAdapter newAdapter() {
        return new T02TeacherMembershipAdapter(
                T02RestClientFactory.create(RestClient.builder(),
                        gateway.baseUrl() + "/", properties, tokenProvider),
                properties);
    }

    private static String membershipUrl(String courseId) {
        return membershipUrl(courseId, TEACHER_ID);
    }

    private static String membershipUrl(String courseId, String teacherId) {
        return "/api/course/course-cohorts/" + courseId + "/teaching-memberships/" + teacherId;
    }

    private static String body(String role, boolean active) {
        String roleJson = role == null ? "null" : "\"" + role + "\"";
        return "{\"course_cohort_id\":\"" + COURSE_ID + "\",\"user_id\":\"" + TEACHER_ID
                + "\",\"active\":" + active + ",\"role\":" + roleJson + "}";
    }

    private void stubMembership(String json) {
        gateway.stubFor(get(urlPathEqualTo(membershipUrl(COURSE_ID)))
                .willReturn(aResponse().withStatus(HttpStatus.OK.value()).withHeader("Content-Type", JSON).withBody(json)));
    }

    private void stubStatus(HttpStatus status) {
        gateway.stubFor(get(urlPathEqualTo(membershipUrl(COURSE_ID)))
                .willReturn(aResponse().withStatus(status.value())));
    }

    @Test
    @DisplayName("An active GESTOR assignment manages the cohort in the requested organization")
    void isManager_activeGestor_returnsTrue() {
        // GIVEN
        stubMembership(body("GESTOR", true));

        // WHEN
        boolean manager = newAdapter().isManager(COURSE_ID, TEACHER_ID, ORGANIZATION);

        // THEN
        assertTrue(manager);
        gateway.verify(1, getRequestedFor(urlPathEqualTo(membershipUrl(COURSE_ID)))
                .withQueryParam("organization_id", equalTo(ORGANIZATION)));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"PROFESSOR", "PROFESSOR_READ_ONLY", "STUDENT", "UNKNOWN"})
    @DisplayName("A teaching or unknown role is not a GESTOR assignment")
    void isManager_otherRole_returnsFalse(String role) {
        // GIVEN
        stubMembership(body(role, true));

        // WHEN
        boolean manager = newAdapter().isManager(COURSE_ID, TEACHER_ID, ORGANIZATION);

        // THEN
        assertFalse(manager);
    }

    @Test
    @DisplayName("An inactive GESTOR does not manage the cohort")
    void isManager_inactiveGestor_returnsFalse() {
        // GIVEN
        stubMembership(body("GESTOR", false));

        // WHEN
        boolean manager = newAdapter().isManager(COURSE_ID, TEACHER_ID, ORGANIZATION);

        // THEN
        assertFalse(manager);
    }

    @Test
    @DisplayName("Removing GESTOR from configured staff roles also disables management")
    void isManager_gestorRoleDisabled_returnsFalse() {
        // GIVEN
        properties.setTeacherRoles(List.of("PROFESSOR"));
        stubMembership(body("GESTOR", true));

        // WHEN
        boolean manager = newAdapter().isManager(COURSE_ID, TEACHER_ID, ORGANIZATION);

        // THEN
        assertFalse(manager);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"invalid"})
    @DisplayName("GESTOR membership without a valid organization never calls T02")
    void isManager_invalidOrganization_returnsFalse(String organizationId) {
        // GIVEN an organization that cannot be trusted

        // WHEN
        boolean manager = newAdapter().isManager(COURSE_ID, TEACHER_ID, organizationId);

        // THEN
        assertFalse(manager);
        gateway.verify(0, anyRequestedFor(anyUrl()));
    }

    @ParameterizedTest
    @ValueSource(ints = {403, 404, 500})
    @DisplayName("A rejected or unavailable membership fails closed for GESTOR")
    void isManager_rejectedMembership_returnsFalse(int status) {
        // GIVEN
        gateway.stubFor(get(urlPathEqualTo(membershipUrl(COURSE_ID)))
                .willReturn(aResponse().withStatus(status)));

        // WHEN
        boolean manager = newAdapter().isManager(COURSE_ID, TEACHER_ID, ORGANIZATION);

        // THEN
        assertFalse(manager);
    }

    @Test
    @DisplayName("A disabled T02 integration never confirms management")
    void isManager_disabledAdapter_returnsFalse() {
        // GIVEN
        FailClosedTeacherMembershipAdapter adapter = new FailClosedTeacherMembershipAdapter();

        // WHEN
        boolean manager = adapter.isManager(COURSE_ID, TEACHER_ID, ORGANIZATION);

        // THEN
        assertFalse(manager);
    }

    @Test
    @DisplayName("A professor with an active assignment is a member, asked with the service token")
    void isMember_activeProfessor_returnsTrueAndAsksT02WithToken() {
        // GIVEN
        stubMembership(body("PROFESSOR", true));

        // WHEN
        boolean member = newAdapter().isMember(COURSE_ID, TEACHER_ID, ORGANIZATION);

        // THEN
        assertTrue(member, "a professor with an active assignment is a member");
        gateway.verify(1, getRequestedFor(urlPathEqualTo(membershipUrl(COURSE_ID)))
                .withHeader("Authorization", equalTo("Bearer tok-1")));
    }

    @Test
    @DisplayName("T02 is always asked within the organization of the request, as organization_id")
    void isMember_asksT02WithTheOrganizationOfTheRequest() {
        // GIVEN
        stubMembership(body("PROFESSOR", true));

        // WHEN
        newAdapter().isMember(COURSE_ID, TEACHER_ID, ORGANIZATION);

        // THEN: the course registration of the report access relies on this scoping
        gateway.verify(1, getRequestedFor(urlPathEqualTo(membershipUrl(COURSE_ID)))
                .withQueryParam("organization_id", equalTo(ORGANIZATION)));
    }

    @Test
    @DisplayName("A cohort T02 does not find within the organization asked is not a member")
    void isMember_t02ScopesByOrganization_anotherOrganizationIsNotMember() {
        // GIVEN: T02 answers only inside the organization that owns the cohort, and 404 for any other
        // (its teachingMembershipScopesServicePrincipalsByOrganization test)
        gateway.stubFor(get(urlPathEqualTo(membershipUrl(COURSE_ID)))
                .withQueryParam("organization_id", equalTo(ORGANIZATION))
                .willReturn(aResponse().withStatus(HttpStatus.OK.value()).withHeader("Content-Type", JSON)
                        .withBody(body("PROFESSOR", true))));
        String otherOrganization = TestOrganizations.OTHER_ORGANIZATION_ID.toString();

        // WHEN
        boolean ownOrganization = newAdapter().isMember(COURSE_ID, TEACHER_ID, ORGANIZATION);
        boolean anotherOrganization = newAdapter().isMember(COURSE_ID, TEACHER_ID, otherOrganization);

        // THEN: the same professor of the same cohort is a member only in the owning organization
        assertTrue(ownOrganization, "the organization that owns the cohort confirms the membership");
        assertFalse(anotherOrganization, "another organization gets T02's 404, which is a plain no");
    }

    @Test
    @DisplayName("A read-only professor is a member")
    void isMember_readOnlyProfessor_returnsTrue() {
        // GIVEN
        stubMembership(body("PROFESSOR_READ_ONLY", true));

        // WHEN
        boolean member = newAdapter().isMember(COURSE_ID, TEACHER_ID, ORGANIZATION);

        // THEN
        assertTrue(member, "read only professors still read the reports of their cohort");
    }

    @Test
    @DisplayName("The cohort GESTOR role is a teacher role by default (audit BO-006)")
    void isMember_activeGestorWithDefaultRoles_returnsTrue() {
        // GIVEN the default teacher roles and an active GESTOR of the cohort
        stubMembership(body("GESTOR", true));

        // WHEN
        boolean member = newAdapter().isMember(COURSE_ID, TEACHER_ID, ORGANIZATION);

        // THEN
        assertTrue(member, "GESTOR is one of the three staff roles of T02");
    }

    @Test
    @DisplayName("The cohort GESTOR role is not a member when it is removed from the teacher roles")
    void isMember_gestorRoleRemovedFromTeacherRoles_returnsFalse() {
        // GIVEN
        properties.setTeacherRoles(List.of("PROFESSOR", "PROFESSOR_READ_ONLY"));
        stubMembership(body("GESTOR", true));

        // WHEN
        boolean member = newAdapter().isMember(COURSE_ID, TEACHER_ID, ORGANIZATION);

        // THEN
        assertFalse(member, "the teacher roles are configurable");
    }

    @Test
    @DisplayName("An inactive assignment is not a member")
    void isMember_inactiveAssignment_returnsFalse() {
        // GIVEN
        stubMembership(body("PROFESSOR", false));

        // WHEN
        boolean member = newAdapter().isMember(COURSE_ID, TEACHER_ID, ORGANIZATION);

        // THEN
        assertFalse(member, "the role alone does not grant access when the assignment is not active");
    }

    @Test
    @DisplayName("An answer without the active flag is not a member")
    void isMember_activeMissing_returnsFalse() {
        // GIVEN
        stubMembership("{\"course_cohort_id\":\"" + COURSE_ID + "\",\"role\":\"PROFESSOR\"}");

        // WHEN
        boolean member = newAdapter().isMember(COURSE_ID, TEACHER_ID, ORGANIZATION);

        // THEN
        assertFalse(member, "a missing active flag is not true");
    }

    @Test
    @DisplayName("An answer without role is not a member")
    void isMember_roleNull_returnsFalse() {
        // GIVEN
        stubMembership(body(null, true));

        // WHEN
        boolean member = newAdapter().isMember(COURSE_ID, TEACHER_ID, ORGANIZATION);

        // THEN
        assertFalse(member, "no role means no teaching staff");
    }

    @Test
    @DisplayName("A role T02 adds later is not a teacher role")
    void isMember_unknownRole_returnsFalse() {
        // GIVEN
        stubMembership(body("TEACHING_ASSISTANT", true));

        // WHEN
        boolean member = newAdapter().isMember(COURSE_ID, TEACHER_ID, ORGANIZATION);

        // THEN
        assertFalse(member, "only the configured roles count");
    }

    @Test
    @DisplayName("Fields that T02 adds later are ignored")
    void isMember_answerWithUnknownFields_ignoresThemAndReturnsTrue() {
        // GIVEN
        stubMembership("{\"role\":\"PROFESSOR\",\"active\":true,\"new_field\":{\"a\":1}}");

        // WHEN
        boolean member = newAdapter().isMember(COURSE_ID, TEACHER_ID, ORGANIZATION);

        // THEN
        assertTrue(member, "an unknown field must not break the read");
    }

    @Test
    @DisplayName("An empty answer is not a member")
    void isMember_emptyBody_returnsFalse() {
        // GIVEN
        stubMembership("");

        // WHEN
        boolean member = newAdapter().isMember(COURSE_ID, TEACHER_ID, ORGANIZATION);

        // THEN
        assertFalse(member, "no body means no confirmation");
    }

    @Test
    @DisplayName("An answer that is not JSON is not a member")
    void isMember_malformedBody_returnsFalse() {
        // GIVEN
        stubMembership("<html>bad gateway page</html>");

        // WHEN
        boolean member = newAdapter().isMember(COURSE_ID, TEACHER_ID, ORGANIZATION);

        // THEN
        assertFalse(member, "a body that cannot be read fails closed");
    }

    @Test
    @DisplayName("A 403 from T02 is not a member")
    void isMember_forbidden_returnsFalse() {
        // GIVEN
        stubStatus(HttpStatus.FORBIDDEN);

        // WHEN
        boolean member = newAdapter().isMember(COURSE_ID, TEACHER_ID, ORGANIZATION);

        // THEN
        assertFalse(member, "a rejected check is a no");
    }

    @Test
    @DisplayName("A 404 from T02 for a missing cohort or a user without assignment is not a member")
    void isMember_notFound_returnsFalse() {
        // GIVEN
        stubStatus(HttpStatus.NOT_FOUND);

        // WHEN
        boolean member = newAdapter().isMember(COURSE_ID, TEACHER_ID, ORGANIZATION);

        // THEN
        assertFalse(member, "T02 hides both cases behind the same 404");
    }

    @Test
    @DisplayName("A 404 from T02 is logged as info: it is the normal answer for a user who does not teach there")
    void isMember_notFound_logsAtInfoWithoutWarning() {
        // GIVEN
        stubStatus(HttpStatus.NOT_FOUND);

        // WHEN
        newAdapter().isMember(COURSE_ID, TEACHER_ID, ORGANIZATION);

        // THEN
        assertEquals(1, logs.list.size(), "one line for the denial");
        assertEquals(Level.INFO, logs.list.get(0).getLevel());
        assertTrue(logs.list.get(0).getFormattedMessage().contains("404"));
    }

    @ParameterizedTest(name = "a {0} from T02 is logged as a warning")
    @ValueSource(ints = {400, 401, 403})
    @DisplayName("Any other 4xx is a likely misconfiguration and is logged as a warning with the scope and the path")
    void isMember_clientErrorOtherThanNotFound_logsWarningWithScopeAndPath(int status) {
        // GIVEN
        gateway.stubFor(get(urlPathEqualTo(membershipUrl(COURSE_ID)))
                .willReturn(aResponse().withStatus(status)));

        // WHEN
        boolean member = newAdapter().isMember(COURSE_ID, TEACHER_ID, ORGANIZATION);

        // THEN
        assertFalse(member, "still fails closed");
        ILoggingEvent warning = logs.list.stream()
                .filter(event -> event.getLevel() == Level.WARN)
                .findFirst()
                .orElseThrow(() -> new AssertionError("expected a WARN line for status " + status));
        String message = warning.getFormattedMessage();
        assertTrue(message.contains(String.valueOf(status)), "names the status");
        assertTrue(message.contains(SCOPE), "names the scope, so a missing grant is easy to spot");
        assertTrue(message.contains("/teaching-memberships/"), "names the path, so a wrong base-path is easy to spot");
    }

    @Test
    @DisplayName("A token T02 keeps rejecting is renewed once and then the answer is not a member")
    void isMember_unauthorizedTwice_renewsTokenOnceAndReturnsFalse() {
        // GIVEN
        stubStatus(HttpStatus.UNAUTHORIZED);

        // WHEN
        boolean member = newAdapter().isMember(COURSE_ID, TEACHER_ID, ORGANIZATION);

        // THEN
        assertFalse(member, "a 401 after the renewal fails closed");
        verify(tokenProvider).invalidateForOrganization(AUDIENCE, SCOPE, UUID.fromString(ORGANIZATION));
        gateway.verify(2, getRequestedFor(urlPathEqualTo(membershipUrl(COURSE_ID))));
    }

    @Test
    @DisplayName("A 500 from T02 is not a member and does not raise")
    void isMember_serverError_returnsFalse() {
        // GIVEN
        stubStatus(HttpStatus.INTERNAL_SERVER_ERROR);

        // WHEN
        boolean member = newAdapter().isMember(COURSE_ID, TEACHER_ID, ORGANIZATION);

        // THEN
        assertFalse(member, "T02 failing must never become a 500 for the professor");
    }

    @Test
    @DisplayName("A 503 followed by a good answer is retried and the professor is a member")
    void isMember_serviceUnavailableThenOk_retriesAndReturnsTrue() {
        // GIVEN
        String path = membershipUrl(COURSE_ID);
        gateway.stubFor(get(urlPathEqualTo(path)).inScenario("retry").whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(HttpStatus.SERVICE_UNAVAILABLE.value()))
                .willSetStateTo("recovered"));
        gateway.stubFor(get(urlPathEqualTo(path)).inScenario("retry").whenScenarioStateIs("recovered")
                .willReturn(aResponse().withStatus(HttpStatus.OK.value()).withHeader("Content-Type", JSON)
                        .withBody(body("PROFESSOR", true))));

        // WHEN
        boolean member = newAdapter().isMember(COURSE_ID, TEACHER_ID, ORGANIZATION);

        // THEN
        assertTrue(member, "a read is retried once on 503");
        gateway.verify(2, getRequestedFor(urlPathEqualTo(path)));
    }

    @Test
    @DisplayName("A connection that T02 resets is not a member")
    void isMember_connectionReset_returnsFalse() {
        // GIVEN
        gateway.stubFor(get(urlPathEqualTo(membershipUrl(COURSE_ID)))
                .willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));

        // WHEN
        boolean member = newAdapter().isMember(COURSE_ID, TEACHER_ID, ORGANIZATION);

        // THEN
        assertFalse(member, "a network failure fails closed");
    }

    @Test
    @DisplayName("A T02 outage is logged as one warning line without the stack trace")
    void isMember_connectionReset_logsWarningWithoutStackTrace() {
        // GIVEN
        gateway.stubFor(get(urlPathEqualTo(membershipUrl(COURSE_ID)))
                .willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));

        // WHEN
        newAdapter().isMember(COURSE_ID, TEACHER_ID, ORGANIZATION);

        // THEN
        ILoggingEvent warning = logs.list.stream()
                .filter(event -> event.getLevel() == Level.WARN)
                .findFirst()
                .orElseThrow(() -> new AssertionError("expected a WARN line for the outage"));
        assertTrue(warning.getFormattedMessage().contains("unavailable"), "says T02 is unavailable");
        assertNull(warning.getThrowableProxy(), "one line per request, no stack trace");
    }

    @Test
    @DisplayName("An answer slower than the read timeout is not a member")
    void isMember_answerSlowerThanReadTimeout_returnsFalse() {
        // GIVEN
        properties.setReadTimeoutMs(200);
        properties.setMaxReadAttempts(1);
        gateway.stubFor(get(urlPathEqualTo(membershipUrl(COURSE_ID)))
                .willReturn(aResponse().withStatus(HttpStatus.OK.value()).withHeader("Content-Type", JSON)
                        .withBody(body("PROFESSOR", true)).withFixedDelay(1_500)));

        // WHEN
        boolean member = newAdapter().isMember(COURSE_ID, TEACHER_ID, ORGANIZATION);

        // THEN
        assertFalse(member, "a timeout fails closed instead of hanging the report");
    }

    @Test
    @DisplayName("A service token that cannot be obtained is not a member and T02 is never called")
    void isMember_serviceTokenFails_returnsFalseWithoutCallingT02() {
        // GIVEN
        when(tokenProvider.tokenForOrganization(AUDIENCE, SCOPE, UUID.fromString(ORGANIZATION)))
                .thenThrow(new ServiceTokenException(HttpStatus.BAD_GATEWAY, "identity refused the token", null));

        // WHEN
        boolean member = newAdapter().isMember(COURSE_ID, TEACHER_ID, ORGANIZATION);

        // THEN
        assertFalse(member, "a token failure must not become a 500 for the professor");
        gateway.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    @DisplayName("A UUID written in capital letters is accepted and sent as given")
    void isMember_uppercaseUuids_returnsTrue() {
        // GIVEN
        String upperCourse = COURSE_ID.toUpperCase(Locale.ROOT);
        gateway.stubFor(get(urlPathEqualTo(membershipUrl(upperCourse)))
                .willReturn(aResponse().withStatus(HttpStatus.OK.value()).withHeader("Content-Type", JSON)
                        .withBody(body("PROFESSOR", true))));

        // WHEN
        boolean member = newAdapter().isMember(upperCourse, TEACHER_ID, ORGANIZATION);

        // THEN
        assertTrue(member, "the letter case of a UUID is not part of its identity");
    }

    @ParameterizedTest(name = "course id \"{0}\" never reaches T02")
    @NullAndEmptySource
    @ValueSource(strings = {" ", "course-1", "1-1-1-1-1", "../admin", "11111111-1111-4111-8111-11111111111g",
            "11111111-1111-4111-8111-1111111111111"})
    @DisplayName("A course id that is not a canonical UUID is not a member and T02 is not called")
    void isMember_courseIdNotACanonicalUuid_returnsFalseWithoutCallingT02(String courseId) {
        // GIVEN / WHEN
        boolean member = newAdapter().isMember(courseId, TEACHER_ID, ORGANIZATION);

        // THEN
        assertFalse(member, "only a canonical UUID may be put in the URL");
        gateway.verify(0, anyRequestedFor(anyUrl()));
        verify(tokenProvider, never()).tokenFor(anyString(), anyString());
    }

    @ParameterizedTest(name = "teacher id \"{0}\" never reaches T02")
    @NullAndEmptySource
    @ValueSource(strings = {" ", "teacher-1", "1-1-1-1-1", "a&user_id=b", "22222222-2222-4222-8222-22222222222"})
    @DisplayName("A teacher id that is not a canonical UUID is not a member and T02 is not called")
    void isMember_teacherIdNotACanonicalUuid_returnsFalseWithoutCallingT02(String teacherId) {
        // GIVEN / WHEN
        boolean member = newAdapter().isMember(COURSE_ID, teacherId, ORGANIZATION);

        // THEN
        assertFalse(member, "only a canonical UUID may be put in the URL");
        gateway.verify(0, anyRequestedFor(anyUrl()));
        verify(tokenProvider, never()).tokenFor(anyString(), anyString());
    }
}
