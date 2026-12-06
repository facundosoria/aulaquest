package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeException;
import ar.edu.utn.frc.tup.p4.common.exceptions.ExternalServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenException;
import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.reporting.configs.t02.T02ClientProperties;
import ar.edu.utn.frc.tup.p4.reporting.configs.t02.T02RestClientFactory;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.CourseSummaryItemDto;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.http.Fault;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Tests of the check that the courses of a report belong to an organization,
 * against a WireMock Gateway standing in for course-service (T02).
 */
@Tag("unit")
@DisplayName("CohortCourseOrganizationVerifier")
class CohortCourseOrganizationVerifierTest {

    private static final String COURSES_AUDIENCE = "course-service";
    private static final String COURSES_SCOPE = "course.cohorts.read";
    private static final String COURSE = "d4d4d4d4-4444-4444-8444-444444444444";
    private static final String OTHER_COURSE = "e5e5e5e5-5555-4555-8555-555555555555";
    private static final String JSON = "application/json";

    /** Parses only test fixtures used to change individual error fields. */
    private static final ObjectMapper PROBLEMS = new ObjectMapper();

    private final T02ClientProperties t02 = new T02ClientProperties();
    private WireMockServer gateway;
    private ServiceTokenProvider tokenProvider;

    @BeforeEach
    void setUp() {
        gateway = new WireMockServer(options().dynamicPort());
        gateway.start();
        tokenProvider = mock(ServiceTokenProvider.class);
        when(tokenProvider.tokenForOrganization(COURSES_AUDIENCE, COURSES_SCOPE, TestOrganizations.ORGANIZATION_ID))
                .thenReturn("tok-courses");
    }

    @AfterEach
    void tearDown() {
        gateway.stop();
    }

    private CohortCourseOrganizationVerifier newVerifier() {
        t02.setRetryBackoffMs(0);
        RestClient courses = T02RestClientFactory.createForCohortVerification(RestClient.builder(),
                gateway.baseUrl() + "/", t02);
        return new CohortCourseOrganizationVerifier(courses, tokenProvider, t02);
    }

    private void cohortAnswer(String courseId, int status) {
        cohortAnswer(courseId, status, "{\"id\":\"" + courseId + "\",\"course_base_name\":\"Programacion IV\","
                + "\"status\":\"ACTIVE\",\"start_date\":\"2026-03-01\",\"end_date\":\"2026-07-31\"}");
    }

    private void cohortAnswer(String courseId, int status, String body) {
        gateway.stubFor(get(urlPathEqualTo("/api/course/course-cohorts/" + courseId))
                .willReturn(aResponse().withStatus(status).withHeader("Content-Type", JSON).withBody(body)));
    }

    // A course as the front sent it: every printed field differs from what Courses answers.
    private static CourseSummaryItemDto sent(String courseId) {
        return CourseSummaryItemDto.builder()
                .id(courseId)
                .name("Nombre inventado")
                .cohort("Cohorte inventada")
                .status("DRAFT")
                .startDate(LocalDate.of(2020, 1, 1))
                .endDate(LocalDate.of(2020, 2, 1))
                .build();
    }

    @Test
    @DisplayName("Courses found in the organization pass, asked with its token and organization_id")
    void requireAllInOrganization_coursesFound_passes() {
        // GIVEN
        cohortAnswer(COURSE, 200);
        cohortAnswer(OTHER_COURSE, 200);

        // WHEN
        List<CourseSummaryItemDto> verified = newVerifier().requireAllInOrganization(
                List.of(sent(COURSE), sent(OTHER_COURSE), sent(COURSE)), TestOrganizations.ORGANIZATION_ID);

        // THEN
        assertThat(verified).extracting(CourseSummaryItemDto::getId).containsExactly(COURSE, OTHER_COURSE);
        gateway.verify(1, getRequestedFor(urlPathEqualTo("/api/course/course-cohorts/" + COURSE))
                .withQueryParam("organization_id", equalTo(TestOrganizations.ORGANIZATION_ID.toString()))
                .withHeader("Authorization", equalTo("Bearer tok-courses")));
        gateway.verify(1, getRequestedFor(urlPathEqualTo("/api/course/course-cohorts/" + OTHER_COURSE)));
    }

    @Test
    @DisplayName("The report keeps the name, status and dates Courses answers, never the ones sent")
    void requireAllInOrganization_courseFound_takesItsDataFromCourses() {
        // GIVEN
        cohortAnswer(COURSE, 200);

        // WHEN
        CourseSummaryItemDto verified = newVerifier().requireAllInOrganization(
                List.of(sent(COURSE)), TestOrganizations.ORGANIZATION_ID).get(0);

        // THEN
        assertEquals(COURSE, verified.getId());
        assertEquals("Programacion IV", verified.getName());
        assertNull(verified.getCohort());
        assertEquals("ACTIVE", verified.getStatus());
        assertEquals(LocalDate.of(2026, 3, 1), verified.getStartDate());
        assertEquals(LocalDate.of(2026, 7, 31), verified.getEndDate());
    }

    @Test
    @DisplayName("The display name of the cohort settings is preferred to the course name")
    void requireAllInOrganization_cohortWithDisplayName_takesTheDisplayName() {
        // GIVEN
        cohortAnswer(COURSE, 200, "{\"course_base_name\":\"Programacion IV\",\"status\":\"ACTIVE\","
                + "\"settings\":{\"display_name\":\"  Programacion IV - Comision A  \"}}");

        // WHEN
        CourseSummaryItemDto verified = newVerifier().requireAllInOrganization(
                List.of(sent(COURSE)), TestOrganizations.ORGANIZATION_ID).get(0);

        // THEN
        assertEquals("Programacion IV - Comision A", verified.getName());
    }

    @Test
    @DisplayName("A course Courses does not know in the organization gets 403 without naming it")
    void requireAllInOrganization_courseNotFound_throwsMismatch() {
        // GIVEN
        cohortAnswer(COURSE, 200);
        cohortAnswer(OTHER_COURSE, 404, "{\"status\":404,\"code\":\"COURSE_COHORT_NOT_FOUND\"}");

        // WHEN
        BackofficeException exception = assertThrows(BackofficeException.class, () -> newVerifier()
                .requireAllInOrganization(List.of(sent(COURSE), sent(OTHER_COURSE)),
                        TestOrganizations.ORGANIZATION_ID));

        // THEN
        assertEquals(HttpStatus.FORBIDDEN, HttpStatus.valueOf(exception.getStatusCode().value()));
        assertEquals(BackofficeErrorCode.ORGANIZATION_MISMATCH, exception.getErrorCode());
        assertEquals(Map.of("field", "organization_summary.courses"), exception.getParams());
        assertThat(exception.getMessage()).doesNotContain(OTHER_COURSE);
    }

    @ParameterizedTest(name = "A 404 with body {0} gets 503")
    @ValueSource(strings = {"{\"status\":404,\"code\":\"ROUTE_NOT_FOUND\"}", "{\"status\":404}", "not json", ""})
    @DisplayName("A 404 that is not a missing cohort (Gateway, unknown route) fails closed with 503")
    void requireAllInOrganization_otherNotFound_throwsUnavailable(String body) {
        // GIVEN
        cohortAnswer(COURSE, 404, body);

        // WHEN / THEN
        assertThrows(ExternalServiceUnavailableException.class, () -> newVerifier()
                .requireAllInOrganization(List.of(sent(COURSE)), TestOrganizations.ORGANIZATION_ID));
    }

    @Test
    @DisplayName("A success without a body fails closed with 503")
    void requireAllInOrganization_emptyAnswer_throwsUnavailable() {
        // GIVEN
        gateway.stubFor(get(urlPathEqualTo("/api/course/course-cohorts/" + COURSE))
                .willReturn(aResponse().withStatus(200)));

        // WHEN / THEN
        assertThrows(ExternalServiceUnavailableException.class, () -> newVerifier()
                .requireAllInOrganization(List.of(sent(COURSE)), TestOrganizations.ORGANIZATION_ID));
    }

    @Test
    @DisplayName("An identifier that is not a UUID gets 403 without asking Courses")
    void requireAllInOrganization_notAUuid_throwsMismatch() {
        // WHEN
        BackofficeException exception = assertThrows(BackofficeException.class, () -> newVerifier()
                .requireAllInOrganization(List.of(sent("not-a-uuid")), TestOrganizations.ORGANIZATION_ID));

        // THEN
        assertEquals(BackofficeErrorCode.ORGANIZATION_MISMATCH, exception.getErrorCode());
        assertThat(gateway.getAllServeEvents()).isEmpty();
    }

    @ParameterizedTest(name = "Courses answering {0} gets 503")
    @ValueSource(ints = {401, 403, 429, 500, 503})
    @DisplayName("Courses rejecting or failing fails closed with 503")
    void requireAllInOrganization_courseServiceFails_throwsUnavailable(int status) {
        // GIVEN
        cohortAnswer(COURSE, status);

        // WHEN
        ExternalServiceUnavailableException exception = assertThrows(ExternalServiceUnavailableException.class,
                () -> newVerifier().requireAllInOrganization(List.of(sent(COURSE)), TestOrganizations.ORGANIZATION_ID));

        // THEN
        assertEquals(HttpStatusCode.valueOf(503), exception.getStatusCode());
    }

    @Test
    @DisplayName("A dropped connection fails closed with 503")
    void requireAllInOrganization_connectionReset_throwsUnavailable() {
        // GIVEN
        gateway.stubFor(get(urlPathEqualTo("/api/course/course-cohorts/" + COURSE))
                .willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));

        // WHEN / THEN
        assertThrows(ExternalServiceUnavailableException.class,
                () -> newVerifier().requireAllInOrganization(List.of(sent(COURSE)), TestOrganizations.ORGANIZATION_ID));
    }

    @Test
    @DisplayName("Without a service token it fails closed with 503")
    void requireAllInOrganization_noServiceToken_throwsUnavailable() {
        // GIVEN
        when(tokenProvider.tokenForOrganization(COURSES_AUDIENCE, COURSES_SCOPE, TestOrganizations.ORGANIZATION_ID))
                .thenThrow(new ServiceTokenException(HttpStatus.SERVICE_UNAVAILABLE, "no token", null));

        // WHEN / THEN
        assertThrows(ExternalServiceUnavailableException.class,
                () -> newVerifier().requireAllInOrganization(List.of(sent(COURSE)), TestOrganizations.ORGANIZATION_ID));
    }

    // ---- Cohort-absence 404 signature and identity hardening -------------------------------

    @Test
    @DisplayName("The redacted production 404 rejects with 403 before querying subsequent cohorts")
    void requireAllInOrganization_observedCohortAbsence_failsFast() {
        // GIVEN
        cohortAnswer(COURSE, 404, """
                {"detail":"Course Cohort not found",
                 "instance":"/api/course/course-cohorts/d4d4d4d4-4444-4444-8444-444444444444",
                 "status":404,"title":"Not Found","type":"https://tpi.utn.frc/errors/resource-not-found",
                 "code":"NOT_FOUND","params":{},"errors":[],"message":"Course Cohort not found"}
                """);

        // WHEN
        BackofficeException failure = selectionMismatch(List.of(sent(COURSE), sent(OTHER_COURSE)));

        // THEN
        assertEquals(HttpStatus.FORBIDDEN.value(), failure.getStatusCode().value());
        assertEquals(BackofficeErrorCode.ORGANIZATION_MISMATCH, failure.getErrorCode());
        assertThat(failure.getMessage()).doesNotContain(COURSE);
        gateway.verify(0, getRequestedFor(urlPathEqualTo("/api/course/course-cohorts/" + OTHER_COURSE)));
    }

    @Test
    @DisplayName("The dedicated code accepts extra fields without requiring the standard signature")
    void requireAllInOrganization_dedicatedCodeWithExtraField_throwsMismatch() {
        // GIVEN
        cohortAnswer(COURSE, 404, "{\"code\":\"COURSE_COHORT_NOT_FOUND\",\"title\":\"Legacy problem\"}");

        // WHEN
        BackofficeException failure = selectionMismatch(List.of(sent(COURSE)));

        // THEN
        assertEquals(HttpStatus.FORBIDDEN.value(), failure.getStatusCode().value());
        assertEquals(BackofficeErrorCode.ORGANIZATION_MISMATCH, failure.getErrorCode());
    }

    @Test
    @DisplayName("Standard problems at exactly 8192 UTF-8 bytes are classified as cohort absence")
    void requireAllInOrganization_standardProblemAtByteLimit_throwsMismatch() {
        // GIVEN
        cohortAnswer(COURSE, 404, paddedStandardProblem(8192));

        // WHEN
        BackofficeException failure = selectionMismatch(List.of(sent(COURSE)));

        // THEN
        assertEquals(HttpStatus.FORBIDDEN.value(), failure.getStatusCode().value());
        assertEquals(BackofficeErrorCode.ORGANIZATION_MISMATCH, failure.getErrorCode());
    }

    private static String paddedStandardProblem(int byteLength) {
        String prefix = standardNotFound("/api/course/course-cohorts/" + COURSE).stripTrailing();
        prefix = prefix.substring(0, prefix.length() - 1) + ",\"padding\":\"\u00e9";
        int remaining = byteLength - (prefix + "\"}").getBytes(StandardCharsets.UTF_8).length;
        return prefix + "x".repeat(remaining) + "\"}";
    }

    private BackofficeException selectionMismatch(List<CourseSummaryItemDto> courses) {
        return assertThrows(BackofficeException.class,
                () -> newVerifier().requireAllInOrganization(courses, TestOrganizations.ORGANIZATION_ID));
    }

    @Test
    @DisplayName("An explicitly selected standard missing cohort is rejected through the mismatch contract")
    void requireAllInOrganization_standardCohortNotFound_throwsMismatch() {
        // GIVEN
        cohortAnswer(COURSE, 404, standardNotFound("/api/course/course-cohorts/" + COURSE));

        // WHEN
        BackofficeException exception = selectionMismatch(List.of(sent(COURSE)));

        // THEN
        assertEquals(HttpStatus.FORBIDDEN, HttpStatus.valueOf(exception.getStatusCode().value()));
        assertEquals(BackofficeErrorCode.ORGANIZATION_MISMATCH, exception.getErrorCode());
        assertThat(exception.getMessage()).doesNotContain(COURSE);
    }

    @ParameterizedTest
    @MethodSource("unrecognizedStandardProblems")
    @DisplayName("Incomplete, contradictory and malformed standard problems remain dependency failures")
    void requireAllInOrganization_unrecognizedStandardProblem_throwsUnavailable(String body) {
        // GIVEN
        cohortAnswer(COURSE, 404, body);

        // WHEN
        ExternalServiceUnavailableException exception = assertThrows(ExternalServiceUnavailableException.class,
                () -> newVerifier().requireAllInOrganization(List.of(sent(COURSE)), TestOrganizations.ORGANIZATION_ID));

        // THEN
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE.value(), exception.getStatusCode().value());
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 401, 403, 429, 500, 503})
    @DisplayName("A standard missing-cohort body with a non-404 transport status is never an absence")
    void requireAllInOrganization_standardBodyWithOtherStatus_throwsUnavailable(int status) {
        // GIVEN
        cohortAnswer(COURSE, status, standardNotFound("/api/course/course-cohorts/" + COURSE));

        // WHEN
        ExternalServiceUnavailableException failure = assertThrows(ExternalServiceUnavailableException.class,
                () -> newVerifier().requireAllInOrganization(List.of(sent(COURSE)), TestOrganizations.ORGANIZATION_ID));

        // THEN
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE.value(), failure.getStatusCode().value());
        if (status == HttpStatus.UNAUTHORIZED.value()) {
            verify(tokenProvider).invalidateForOrganization(
                    COURSES_AUDIENCE, COURSES_SCOPE, TestOrganizations.ORGANIZATION_ID);
        } else {
            verify(tokenProvider, never()).invalidateForOrganization(
                    COURSES_AUDIENCE, COURSES_SCOPE, TestOrganizations.ORGANIZATION_ID);
        }
    }

    @Test
    @DisplayName("Standard resource matching follows the configured base and cohort paths")
    void requireAllInOrganization_customConfiguredPaths_recognizesExactResource() {
        // GIVEN
        t02.setBasePath("/custom/courses/");
        t02.setCohortPath("/cohorts/{courseCohortId}");
        String resourcePath = "/custom/courses/cohorts/" + COURSE;
        gateway.stubFor(get(urlPathEqualTo(resourcePath)).willReturn(aResponse().withStatus(404)
                .withHeader("Content-Type", JSON).withBody(standardNotFound(resourcePath))));

        // WHEN
        BackofficeException failure = selectionMismatch(List.of(sent(COURSE)));

        // THEN
        assertEquals(HttpStatus.FORBIDDEN.value(), failure.getStatusCode().value());
        assertEquals(BackofficeErrorCode.ORGANIZATION_MISMATCH, failure.getErrorCode());
        gateway.verify(1, getRequestedFor(urlPathEqualTo(resourcePath)));
    }

    @Test
    @DisplayName("Standard matching includes a Gateway base URL path prefix from the actual request")
    void requireAllInOrganization_gatewayPathPrefix_recognizesExactResource() {
        // GIVEN
        String resourcePath = "/edge/api/course/course-cohorts/" + COURSE;
        gateway.stubFor(get(urlPathEqualTo(resourcePath)).willReturn(aResponse().withStatus(404)
                .withHeader("Content-Type", JSON).withBody(standardNotFound(resourcePath))));
        t02.setRetryBackoffMs(0);
        RestClient courses = T02RestClientFactory.createForCohortVerification(RestClient.builder(),
                gateway.baseUrl() + "/edge/", t02);
        CohortCourseOrganizationVerifier verifier = new CohortCourseOrganizationVerifier(courses, tokenProvider, t02);

        // WHEN
        BackofficeException failure = assertThrows(BackofficeException.class,
                () -> verifier.requireAllInOrganization(List.of(sent(COURSE)), TestOrganizations.ORGANIZATION_ID));

        // THEN
        assertEquals(HttpStatus.FORBIDDEN.value(), failure.getStatusCode().value());
        assertEquals(BackofficeErrorCode.ORGANIZATION_MISMATCH, failure.getErrorCode());
        gateway.verify(1, getRequestedFor(urlPathEqualTo(resourcePath)));
    }

    @ParameterizedTest(name = "Foreign or non-canonical organization_id {0} fails closed with 503")
    @ValueSource(strings = {"22222222-2222-4222-8222-222222222222", "not-a-uuid", "1-1-1-1-1"})
    @DisplayName("A by-id response carrying a foreign or invalid organization_id fails closed with 503 without logging IDs")
    void requireAllInOrganization_mismatchedOrganizationId_throwsUnavailable(String returnedOrgId) {
        // GIVEN
        cohortAnswer(COURSE, 200, "{\"id\":\"" + COURSE + "\",\"organization_id\":\"" + returnedOrgId
                + "\",\"course_base_name\":\"Programacion IV\",\"status\":\"ACTIVE\"}");
        Logger logger = (Logger) LoggerFactory.getLogger(CohortCourseOrganizationVerifier.class);
        ListAppender<ILoggingEvent> logs = new ListAppender<>();
        logs.start();
        logger.addAppender(logs);
        try {
            // WHEN
            ExternalServiceUnavailableException failure = assertThrows(ExternalServiceUnavailableException.class,
                    () -> newVerifier().requireAllInOrganization(
                            List.of(sent(COURSE)), TestOrganizations.ORGANIZATION_ID));

            // THEN
            assertEquals(HttpStatus.SERVICE_UNAVAILABLE.value(), failure.getStatusCode().value());
            assertThat(logs.list).anySatisfy(event -> {
                assertThat(event.getLevel()).isEqualTo(Level.WARN);
                assertThat(event.getFormattedMessage()).contains("mismatched organization_id");
                assertThat(event.getFormattedMessage()).doesNotContain(COURSE, returnedOrgId,
                        TestOrganizations.ORGANIZATION_ID.toString(), "tok-courses", "Bearer");
            });
        } finally {
            logger.detachAppender(logs);
            logs.stop();
        }
    }

    @ParameterizedTest(name = "Mismatched or non-canonical id {0} fails closed with 503")
    @ValueSource(strings = {OTHER_COURSE, "not-a-uuid", "1-1-1-1-1"})
    @DisplayName("A by-id response carrying a different or invalid cohort id fails closed with 503")
    void requireAllInOrganization_mismatchedCohortId_throwsUnavailable(String returnedId) {
        // GIVEN
        cohortAnswer(COURSE, 200, "{\"id\":\"" + returnedId + "\",\"organization_id\":\""
                + TestOrganizations.ORGANIZATION_ID + "\",\"course_base_name\":\"Programacion IV\"}");

        // WHEN
        ExternalServiceUnavailableException failure = assertThrows(ExternalServiceUnavailableException.class,
                () -> newVerifier().requireAllInOrganization(
                        List.of(sent(COURSE)), TestOrganizations.ORGANIZATION_ID));

        // THEN
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE.value(), failure.getStatusCode().value());
    }

    @Test
    @DisplayName("A by-id response with matching uppercase canonical id and organization_id is accepted")
    void requireAllInOrganization_matchingUppercaseIdentity_passes() {
        // GIVEN
        cohortAnswer(COURSE, 200, "{\"id\":\"" + COURSE.toUpperCase(Locale.ROOT) + "\",\"organization_id\":\""
                + TestOrganizations.ORGANIZATION_ID.toString().toUpperCase(Locale.ROOT)
                + "\",\"course_base_name\":\"Programacion IV\",\"status\":\"ACTIVE\"}");

        // WHEN
        List<CourseSummaryItemDto> verified = newVerifier().requireAllInOrganization(
                List.of(sent(COURSE)), TestOrganizations.ORGANIZATION_ID);

        // THEN
        assertThat(verified).extracting(CourseSummaryItemDto::getId).containsExactly(COURSE);
    }

    /** Builds the complete observed Courses resource-error signature.
     * @param resourcePath exact request path, without its organization query
     * @return standard resource ProblemDetail JSON
     */
    private static String standardNotFound(String resourcePath) {
        return """
                {"status":404,"code":"NOT_FOUND","detail":"Course Cohort not found",
                 "type":"https://tpi.utn.frc/errors/resource-not-found","instance":"%s"}
                """.formatted(resourcePath);
    }

    /** Provides absent/wrong fields, coercion traps and non-resource failures.
     * @return bodies that must never qualify as recognized resource absence
     * @throws JsonProcessingException if a test fixture is malformed unexpectedly
     */
    private static Stream<String> unrecognizedStandardProblems() throws JsonProcessingException {
        String resourcePath = "/api/course/course-cohorts/" + COURSE;
        ObjectNode valid = (ObjectNode) PROBLEMS.readTree(standardNotFound(resourcePath));
        List<String> bodies = new ArrayList<>(List.of("", "not json", "null", "[]", "123", "true", "\"text\""));
        for (String field : List.of("status", "code", "detail", "type", "instance")) {
            ObjectNode missing = valid.deepCopy();
            missing.remove(field);
            bodies.add(missing.toString());
            for (String wrong : List.of("null", "true", "[]", "{}", "123", "\"\"")) {
                ObjectNode changed = valid.deepCopy();
                changed.set(field, PROBLEMS.readTree(wrong));
                bodies.add(changed.toString());
            }
        }
        for (String wrongStatus : List.of("\"404\"", "404.0", "4294967700", "403")) {
            ObjectNode changed = valid.deepCopy();
            changed.set("status", PROBLEMS.readTree(wrongStatus));
            bodies.add(changed.toString());
        }
        for (String wrongPath : List.of("/api/course/course-cohorts/" + OTHER_COURSE, "/gateway/" + COURSE,
                resourcePath + "?organization_id=anything", resourcePath + "#fragment", resourcePath + "/extra",
                resourcePath + "/", resourcePath + " ",
                "https://courses.example" + resourcePath, "/prefix" + resourcePath,
                resourcePath.replace(COURSE, "%64" + COURSE.substring(1)))) {
            bodies.add(standardNotFound(wrongPath));
        }
        for (String[] wrongText : List.of(new String[]{"code", "ROUTE_NOT_FOUND"},
                new String[]{"detail", "Course not found"}, new String[]{"type", "about:blank"})) {
            ObjectNode changed = valid.deepCopy();
            changed.put(wrongText[0], wrongText[1]);
            bodies.add(changed.toString());
        }
        bodies.add(standardNotFound(resourcePath) + " trailing-garbage");
        bodies.add(standardNotFound(resourcePath) + " {}");
        bodies.add(standardNotFound(resourcePath).replace("\"status\":404", "\"status\":403,\"status\":404"));
        bodies.add(standardNotFound(resourcePath).replace("\"code\":\"NOT_FOUND\"",
                "\"code\":\"ROUTE_NOT_FOUND\",\"code\":\"NOT_FOUND\""));
        for (String field : List.of("code", "detail", "type", "instance")) {
            String duplicate = "\"%s\":\"conflicting\"".formatted(field);
            String original = "\"%s\":%s".formatted(field, valid.get(field));
            String compact = valid.toString();
            bodies.add(compact.replace(original, duplicate + "," + original));
            bodies.add(compact.replace(original, original + "," + duplicate));
        }
        bodies.add("{\"code\":\"COURSE_COHORT_NOT_FOUND\"} {}");
        bodies.add("{\"code\":\"ROUTE_NOT_FOUND\",\"code\":\"COURSE_COHORT_NOT_FOUND\"}");
        bodies.add("{\"code\":\"COURSE_COHORT_NOT_FOUND\",\"padding\":\"" + "x".repeat(8192) + "\"}");
        bodies.add(paddedStandardProblem(8193));
        bodies.add("{\"code\":\"COURSE_COHORT_NOT_FOUND\",\"status\":403}");
        bodies.add("{\"code\":\"COURSE_COHORT_NOT_FOUND\",\"code\":\"ROUTE_NOT_FOUND\"}");
        bodies.add(valid.toString().replace("\"status\":404", "\"status\":404,\"status\":403"));
        return bodies.stream();
    }

    @Test
    @DisplayName("Malformed UTF-8 in a recognizable 404 problem fails closed with 503")
    void requireAllInOrganization_malformedUtf8_throwsUnavailable() {
        // GIVEN
        String resourcePath = "/api/course/course-cohorts/" + COURSE;
        String problem = standardNotFound(resourcePath).stripTrailing();
        byte[] malformed = (problem.substring(0, problem.length() - 1) + ",\"extra\":\"\u00c3(\"}")
                .getBytes(StandardCharsets.ISO_8859_1);
        gateway.stubFor(get(urlPathEqualTo(resourcePath)).willReturn(aResponse().withStatus(404)
                .withHeader("Content-Type", "application/problem+json;charset=UTF-8").withBody(malformed)));

        // WHEN
        ExternalServiceUnavailableException failure = assertThrows(ExternalServiceUnavailableException.class,
                () -> newVerifier().requireAllInOrganization(List.of(sent(COURSE)), TestOrganizations.ORGANIZATION_ID));

        // THEN
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE.value(), failure.getStatusCode().value());
    }

    @ParameterizedTest
    @MethodSource("invalidCourseIds")
    @DisplayName("Invalid course identifiers are rejected with 403 without any HTTP or token calls")
    void requireAllInOrganization_invalidCourseIds_throwsMismatchWithoutRemoteRead(List<String> selectedIds) {
        // GIVEN
        List<CourseSummaryItemDto> selected = selectedIds.stream().map(CohortCourseOrganizationVerifierTest::sent).toList();

        // WHEN
        BackofficeException failure = selectionMismatch(selected);

        // THEN
        assertEquals(HttpStatus.FORBIDDEN.value(), failure.getStatusCode().value());
        assertEquals(BackofficeErrorCode.ORGANIZATION_MISMATCH, failure.getErrorCode());
        assertThat(gateway.getAllServeEvents()).isEmpty();
        verifyNoInteractions(tokenProvider);
    }

    private static Stream<List<String>> invalidCourseIds() {
        return Stream.of(Arrays.asList(COURSE, null), List.of(COURSE, ""), List.of("  ", COURSE),
                List.of(COURSE, "{" + COURSE + "}"), List.of("legacy-course", COURSE),
                List.of(COURSE, COURSE, "legacy-course"));
    }

    @Test
    @DisplayName("Extracts operational T02 root and settings metadata into CourseSummaryItemDto")
    void requireAllInOrganization_richT02Payload_extractsOperationalMetadata() {
        // GIVEN
        cohortAnswer(COURSE, 200, """
                {
                  "id": "%s",
                  "course_base_id": "base-1",
                  "course_base_name": "Programacion IV",
                  "status": "ACTIVE",
                  "start_date": "2026-08-01",
                  "end_date": "2026-12-05",
                  "ai_enabled": true,
                  "authoring_enabled": true,
                  "calibration_status": "APPROVED",
                  "settings": {
                    "displayName": "Comision 2W2",
                    "modality": "HYBRID",
                    "visibility": "PUBLIC",
                    "enrollmentStartDate": "2026-07-01",
                    "enrollmentDeadline": "2026-07-31",
                    "maxStudents": 45,
                    "gitOrganization": "utn-frc-tup"
                  }
                }
                """.formatted(COURSE));

        // WHEN
        CourseSummaryItemDto verified = newVerifier()
                .requireAllInOrganization(List.of(sent(COURSE)), TestOrganizations.ORGANIZATION_ID)
                .get(0);

        // THEN
        assertEquals("Programacion IV", verified.getSubjectName());
        assertEquals("Comision 2W2", verified.getCohortLabel());
        assertEquals("Comision 2W2", verified.getName());
        assertEquals("HYBRID", verified.getModality());
        assertEquals("PUBLIC", verified.getVisibility());
        assertEquals(LocalDate.of(2026, 7, 1), verified.getEnrollmentStartDate());
        assertEquals(LocalDate.of(2026, 7, 31), verified.getEnrollmentDeadline());
        assertEquals(45, verified.getMaxStudents());
        assertEquals(Boolean.TRUE, verified.getAiEnabled());
        assertEquals(Boolean.TRUE, verified.getAuthoringEnabled());
        assertEquals("APPROVED", verified.getCalibrationStatus());
        assertEquals("utn-frc-tup", verified.getGitOrganization());
    }

    @Test
    @DisplayName("Accepts snake_case settings aliases and degrades invalid optional settings cleanly")
    void requireAllInOrganization_snakeCaseAndInvalidOptionalSettings_degradesCleanly() {
        // GIVEN
        cohortAnswer(COURSE, 200, """
                {
                  "course_base_name": "Algoritmos",
                  "status": "DRAFT",
                  "start_date": "2026-08-10",
                  "end_date": "2026-12-10",
                  "ai_enabled": false,
                  "settings": {
                    "enrollment_start_date": "not-a-date",
                    "enrollment_deadline": "2026-08-05T23:59:00Z",
                    "max_students": "not-a-number",
                    "github_organization": "algoritmos-org"
                  }
                }
                """);

        // WHEN
        CourseSummaryItemDto verified = newVerifier()
                .requireAllInOrganization(List.of(sent(COURSE)), TestOrganizations.ORGANIZATION_ID)
                .get(0);

        // THEN
        assertEquals("Algoritmos", verified.getSubjectName());
        assertNull(verified.getCohortLabel());
        assertNull(verified.getEnrollmentStartDate());
        assertEquals(LocalDate.of(2026, 8, 5), verified.getEnrollmentDeadline());
        assertNull(verified.getMaxStudents());
        assertEquals(Boolean.FALSE, verified.getAiEnabled());
        assertEquals("algoritmos-org", verified.getGitOrganization());
    }
}
