package com.utn.socialnotifications.notifications.iagovernance.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.common.security.IdentityHeaders;
import com.utn.socialnotifications.notifications.iagovernance.model.GovernanceEventType;
import com.utn.socialnotifications.notifications.iagovernance.model.GovernanceSeverity;
import com.utn.socialnotifications.notifications.iagovernance.repository.CourseIaCalibrationRepository;
import com.utn.socialnotifications.notifications.iagovernance.repository.IaGovernanceAlertRepository;
import com.utn.socialnotifications.support.Organizations;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * Checks who may write and read the calibration projection (G02 HU2/6): only internal services
 * report calibration state, and only admins read it.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@SuppressWarnings("PMD.CommentSize")
class IaCalibrationInternalSecurityTest {

    private static final String RESULT_PATH = "/api/notifications/internal/ia/recalibration-result";
    private static final String STATUS_PATH = "/api/notifications/internal/ia/calibration-status";
    private static final String PROJECTION_PATH = "/api/notifications/internal/ia/course-projection";
    private static final UUID COURSE = UUID.fromString("55555555-5555-5555-5555-555555555555");
    private static final UUID DOCENTE = UUID.fromString("66666666-6666-6666-6666-666666666666");

    private final HttpClient client = HttpClient.newHttpClient();

    @LocalServerPort
    private int port;

    @Autowired
    private CourseIaCalibrationRepository calibrationRepository;

    @Autowired
    private IaGovernanceAlertRepository alertRepository;

    @BeforeEach
    void cleanProjection() {
        alertRepository.deleteAll();
        calibrationRepository.deleteAll();
    }

    private static String cohortStartingIn(final Duration margin) {
        return "{\"course_id\":\"" + COURSE + "\",\"course_status\":\"DRAFT\",\"starts_at\":\""
                + Instant.now().plus(margin) + "\",\"titular_docente_id\":\"" + DOCENTE + "\"}";
    }

    private static Map<String, String> service() {
        return Map.of(IdentityHeaders.PRINCIPAL_TYPE, "service",
                IdentityHeaders.SERVICE_ID, "ia-calibration-engine",
                IdentityHeaders.SERVICE_SCOPES, "notifications.ia-calibration.write",
                IdentityHeaders.ORGANIZATION_ID, Organizations.ORG_A.toString());
    }

    private static Map<String, String> serviceWithoutOrganization() {
        return Map.of(IdentityHeaders.PRINCIPAL_TYPE, "service",
                IdentityHeaders.SERVICE_ID, "ia-calibration-engine",
                IdentityHeaders.SERVICE_SCOPES, "notifications.ia-calibration.write");
    }

    private static Map<String, String> user(final String roles) {
        return user(roles, DOCENTE);
    }

    private static Map<String, String> user(final String roles, final UUID userId) {
        return Map.of(IdentityHeaders.PRINCIPAL_TYPE, "user",
                IdentityHeaders.USER_ID, userId.toString(),
                IdentityHeaders.USER_ROLES, roles,
                IdentityHeaders.ORGANIZATION_ID, Organizations.ORG_A.toString());
    }

    private HttpResponse<String> post(final String path, final Map<String, String> headers, final String body)
            throws IOException, InterruptedException {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body));
        headers.forEach(builder::header);
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> get(final String path, final Map<String, String> headers)
            throws IOException, InterruptedException {
        HttpRequest.Builder builder = HttpRequest.newBuilder(
                URI.create("http://localhost:" + port + path)).GET();
        headers.forEach(builder::header);
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static String deviationBody(final String deviation) {
        return "{\"course_id\":\"" + COURSE + "\",\"deviation_metric\":" + deviation + "}";
    }

    @Test
    void rejectsAnonymousReports() throws Exception {
        assertEquals(401, post(RESULT_PATH, Map.of(), deviationBody("8.2")).statusCode());
        assertEquals(0, calibrationRepository.count());
    }

    @Test
    void rejectsAnEndUserEvenWithTheAdminRole() throws Exception {
        assertEquals(403, post(RESULT_PATH, user("ADMIN"), deviationBody("8.2")).statusCode());
        assertEquals(0, calibrationRepository.count());
    }

    @Test
    void acceptsTheCalibrationEngineAndStoresTheDeviation() throws Exception {
        HttpResponse<String> response = post(RESULT_PATH, service(), deviationBody("8.2"));

        assertEquals(200, response.statusCode());
        assertEquals(8.2, calibrationRepository.findById(COURSE).orElseThrow().getLastDeviationScore());
    }

    @Test
    void refusesAServiceCallWithoutOrganizationInsteadOfAssumingOne() throws Exception {
        assertEquals(403, post(RESULT_PATH, serviceWithoutOrganization(), deviationBody("8.2")).statusCode());
        assertEquals(403, post(PROJECTION_PATH, serviceWithoutOrganization(),
                cohortStartingIn(Duration.ofDays(3))).statusCode());
        assertEquals(0, calibrationRepository.count());
    }

    @Test
    void rejectsANegativeDeviation() throws Exception {
        assertEquals(400, post(RESULT_PATH, service(), deviationBody("-1")).statusCode());
        assertEquals(0, calibrationRepository.count());
    }

    @Test
    void rejectsAnEndUserReportingTheCalendarOfACohort() throws Exception {
        assertEquals(403, post(PROJECTION_PATH, user("ADMIN"), cohortStartingIn(Duration.ofDays(30)))
                .statusCode());
        assertEquals(0, calibrationRepository.count());
    }

    @Test
    void acceptsTheCohortCalendarFromAnInternalService() throws Exception {
        HttpResponse<String> response = post(PROJECTION_PATH, service(),
                cohortStartingIn(Duration.ofDays(30)));

        assertEquals(200, response.statusCode());
        assertEquals(DOCENTE, calibrationRepository.findById(COURSE).orElseThrow().getTitularDocenteId());
        assertTrue(alertRepository.findAll().isEmpty(), "30 days away is nowhere near the window");
    }

    @Test
    void alertsOnArrivalWhenTheCohortIsCreatedInsideTheWindow() throws Exception {
        // A cohort created with three days left cannot wait for the next morning sweep: that would
        // spend a third of the remaining margin in silence.
        assertEquals(200, post(PROJECTION_PATH, service(), cohortStartingIn(Duration.ofDays(3)))
                .statusCode());

        assertTrue(alertRepository.findAll().stream()
                        .anyMatch(alert -> DOCENTE.equals(alert.getRecipientId())
                                && alert.getEventType() == GovernanceEventType.CURSO_SIN_CALIBRACION),
                "the docente titular must be alerted the moment the cohort is known");
    }

    @Test
    void aCohortCreatedInsideTheCriticalWindowGoesStraightToCritical() throws Exception {
        post(PROJECTION_PATH, service(), cohortStartingIn(Duration.ofHours(20)));

        assertTrue(alertRepository.findAll().stream()
                        .allMatch(alert -> alert.getSeverity() == GovernanceSeverity.CRITICA),
                "with 20 hours left there is no room for a courtesy warning first");
    }

    @Test
    void reportingTheSameCohortTwiceDoesNotAlertTwice() throws Exception {
        post(PROJECTION_PATH, service(), cohortStartingIn(Duration.ofDays(3)));
        int afterFirst = alertRepository.findAll().size();

        post(PROJECTION_PATH, service(), cohortStartingIn(Duration.ofDays(3)));

        assertEquals(afterFirst, alertRepository.findAll().size(),
                "the courses domain may resend its snapshot; the recipient hears about it once");
    }

    @Test
    void aSingleDimensionOutOfToleranceRaisesTheIncidentThoughTheAverageIsFine() throws Exception {
        // The titular has to be known first: with no admins configured and no docente, there is
        // nobody to alert and the incident would have no recipient at all.
        post(PROJECTION_PATH, service(), cohortStartingIn(Duration.ofDays(60)));
        // PAR-14 is two conditions: an average within 5 points and no dimension beyond 10.
        String body = "{\"course_id\":\"" + COURSE + "\",\"deviation_metric\":2.4,"
                + "\"dimension_deviations\":{\"claridad\":1.2,\"correctitud\":-12.5}}";

        assertEquals(200, post(RESULT_PATH, service(), body).statusCode());
        assertTrue(alertRepository.findAll().stream()
                        .anyMatch(alert -> alert.getEventType() == GovernanceEventType.DESVIO_RECALIBRACION
                                && DOCENTE.equals(alert.getRecipientId())),
                "a dimension 12.5 points off breaks calibration even with a healthy average");
    }

    @Test
    void aRunInsideBothHalvesOfParFourteenRaisesNothing() throws Exception {
        post(PROJECTION_PATH, service(), cohortStartingIn(Duration.ofDays(60)));
        String body = "{\"course_id\":\"" + COURSE + "\",\"deviation_metric\":2.4,"
                + "\"dimension_deviations\":{\"claridad\":1.2,\"correctitud\":-9.5}}";

        assertEquals(200, post(RESULT_PATH, service(), body).statusCode());
        assertTrue(alertRepository.findAll().isEmpty());
    }

    @Test
    void acceptsAnApprovalFromTheEngine() throws Exception {
        String body = "{\"course_id\":\"" + COURSE + "\",\"status\":\"APROBADA\",\"docente_id\":\""
                + DOCENTE + "\"}";

        assertEquals(200, post(STATUS_PATH, service(), body).statusCode());
        assertTrue(calibrationRepository.findById(COURSE).orElseThrow().isApproved());
    }

    @Test
    void rejectsAnApprovalWithoutTheApprovingDocente() throws Exception {
        String body = "{\"course_id\":\"" + COURSE + "\",\"status\":\"APROBADA\"}";

        assertEquals(400, post(STATUS_PATH, service(), body).statusCode());
        assertEquals(0, calibrationRepository.count());
    }

    @Test
    void anAdminReadsTheProjectedCalibrationState() throws Exception {
        post(STATUS_PATH, service(), "{\"course_id\":\"" + COURSE + "\",\"status\":\"EN_PROCESO\"}");

        HttpResponse<String> response = get("/api/notifications/admin/courses/" + COURSE + "/calibration-status",
                user("ADMIN"));

        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("EN_PROCESO"));
    }

    @Test
    void theDocenteTitularReadsTheProjectionOfTheirOwnCourse() throws Exception {
        // The deep link of every alert points here and the docente titular is its main recipient,
        // so answering 403 to them would break the direct access CA3 asks for.
        post(PROJECTION_PATH, service(), cohortStartingIn(Duration.ofDays(60)));

        HttpResponse<String> response = get(
                "/api/notifications/admin/courses/" + COURSE + "/calibration-status", user("PROFESSOR"));

        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("NO_CALIBRADA"));
    }

    @Test
    void aDocenteMayNotReadTheProjectionOfSomebodyElsesCourse() throws Exception {
        post(PROJECTION_PATH, service(), cohortStartingIn(Duration.ofDays(60)));
        UUID anotherDocente = UUID.fromString("99999999-9999-9999-9999-999999999999");

        assertEquals(403, get("/api/notifications/admin/courses/" + COURSE + "/calibration-status",
                user("PROFESSOR", anotherDocente)).statusCode());
    }

    @Test
    void aCourseWithNoTitularProjectedIsReadableOnlyByAdmins() throws Exception {
        // The calibration engine may report on a course the academic calendar has not announced
        // yet, so the projection has no titular and no docente owns it.
        post(STATUS_PATH, service(), "{\"course_id\":\"" + COURSE + "\",\"status\":\"EN_PROCESO\"}");

        assertEquals(403, get("/api/notifications/admin/courses/" + COURSE + "/calibration-status",
                user("PROFESSOR")).statusCode());
        assertEquals(200, get("/api/notifications/admin/courses/" + COURSE + "/calibration-status",
                user("ADMIN")).statusCode());
    }

    @Test
    void aStudentMayNotReadTheProjection() throws Exception {
        assertEquals(403, get("/api/notifications/admin/courses/" + COURSE + "/calibration-status",
                user("STUDENT")).statusCode());
    }

    @Test
    void readingAnUnknownCourseAnswersNotFound() throws Exception {
        assertEquals(404, get("/api/notifications/admin/courses/" + UUID.randomUUID() + "/calibration-status",
                user("ADMIN")).statusCode());
    }
}
