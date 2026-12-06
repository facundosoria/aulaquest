package com.utn.socialnotifications.notifications.iagovernance.bdd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.common.security.IdentityHeaders;
import com.utn.socialnotifications.notifications.iagovernance.listener.CalibrationDeviationListener;
import com.utn.socialnotifications.notifications.iagovernance.model.CalibrationStatus;
import com.utn.socialnotifications.notifications.iagovernance.model.CourseProjection;
import com.utn.socialnotifications.notifications.iagovernance.model.GovernanceEventType;
import com.utn.socialnotifications.notifications.iagovernance.model.GovernanceRecipientType;
import com.utn.socialnotifications.notifications.iagovernance.model.GovernanceSeverity;
import com.utn.socialnotifications.notifications.iagovernance.model.IaGovernanceAlert;
import com.utn.socialnotifications.notifications.iagovernance.model.ProjectedCourseStatus;
import com.utn.socialnotifications.notifications.iagovernance.repository.CourseIaCalibrationRepository;
import com.utn.socialnotifications.notifications.iagovernance.repository.IaGovernanceAlertRepository;
import com.utn.socialnotifications.notifications.iagovernance.repository.IaGovernanceProcessedEventRepository;
import com.utn.socialnotifications.notifications.iagovernance.service.CourseCalibrationProjectionService;
import com.utn.socialnotifications.notifications.iagovernance.service.PreventiveCalibrationScanner;
import com.utn.socialnotifications.notifications.iagovernance.service.PreventiveScanSummary;
import com.utn.socialnotifications.support.Organizations;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * End-to-end validation of the three BDD scenarios of HU2/6 (G02, T07).
 *
 * <p>Each scenario runs over the real projection, the real scan and the real HTTP surface, with
 * the database started by Testcontainers so assertions see what the real table holds.</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "eureka.client.enabled=false",
            "spring.cloud.discovery.enabled=false"
        })
class IaGovernanceBddTest {

    private static final UUID COURSE = UUID.fromString("55555555-5555-5555-5555-555555555555");
    private static final UUID DOCENTE = UUID.fromString("66666666-6666-6666-6666-666666666666");
    private static final UUID ADMIN = UUID.fromString("77777777-7777-7777-7777-777777777777");

    /** 15 March, the start date of the course in scenario 1. */
    private static final Instant MARCH_15 = Instant.parse("2026-03-15T09:00:00Z");

    /** The morning of 8 March, exactly 7 days before the start. */
    private static final Instant MARCH_8_DAWN = Instant.parse("2026-03-08T05:30:00Z");

    private final HttpClient client = HttpClient.newHttpClient();

    @LocalServerPort
    private int port;

    @Autowired
    private CourseCalibrationProjectionService projectionService;

    @Autowired
    private PreventiveCalibrationScanner scanner;

    @Autowired
    private IaGovernanceAlertRepository alertRepository;

    @Autowired
    private CourseIaCalibrationRepository calibrationRepository;

    @Autowired
    private IaGovernanceProcessedEventRepository processedEventRepository;

    @Autowired
    private CalibrationDeviationListener calibrationListener;

    @BeforeEach
    void cleanState() {
        processedEventRepository.deleteAll();
        alertRepository.deleteAll();
        calibrationRepository.deleteAll();
    }

    private static Map<String, String> user(final UUID userId, final String roles) {
        return Map.of(IdentityHeaders.PRINCIPAL_TYPE, "user",
                IdentityHeaders.USER_ID, userId.toString(),
                IdentityHeaders.USER_ROLES, roles,
                IdentityHeaders.ORGANIZATION_ID, Organizations.ORG_A.toString());
    }

    private static Map<String, String> calibrationEngine() {
        return Map.of(IdentityHeaders.PRINCIPAL_TYPE, "service",
                IdentityHeaders.SERVICE_ID, "ia-calibration-engine",
                IdentityHeaders.SERVICE_SCOPES, "notifications.ia-calibration.write",
                IdentityHeaders.ORGANIZATION_ID, Organizations.ORG_A.toString());
    }

    private HttpResponse<String> send(final HttpRequest.Builder builder, final Map<String, String> headers)
            throws IOException, InterruptedException {
        headers.forEach(builder::header);
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> myAlerts(final UUID userId, final String roles)
            throws IOException, InterruptedException {
        return send(HttpRequest.newBuilder(
                URI.create("http://localhost:" + port + "/api/notifications/ia-governance/alerts")).GET(), user(userId, roles));
    }

    private HttpResponse<String> reportDeviation(final double deviation)
            throws IOException, InterruptedException {
        String body = "{\"course_id\":\"" + COURSE + "\",\"deviation_metric\":" + deviation + "}";
        return send(HttpRequest.newBuilder(
                        URI.create("http://localhost:" + port + "/api/notifications/internal/ia/recalibration-result"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)), calibrationEngine());
    }

    private void givenDraftCourseStartingAt(final Instant startsAt) {
        projectionService.projectCourse(Organizations.ORG_A, COURSE,
                new CourseProjection(ProjectedCourseStatus.DRAFT, startsAt, DOCENTE),
                startsAt.minusSeconds(86400 * 30));
    }

    private List<IaGovernanceAlert> alertsOf(final UUID recipient) {
        return alertRepository.findAll().stream()
                .filter(alert -> alert.getRecipientId().equals(recipient))
                .toList();
    }

    @Test
    @DisplayName("Escenario 1: curso en borrador a 7 días del inicio sin calibración aprobada")
    void scenarioOnePreventiveAlertSevenDaysBeforeTheStart() throws Exception {
        givenDraftCourseStartingAt(MARCH_15);

        PreventiveScanSummary summary = scanner.scan(MARCH_8_DAWN);

        assertEquals(1, summary.reviewedCourses());
        assertEquals(1, summary.raisedAlerts(), "only the docente titular is alerted");

        IaGovernanceAlert forDocente = alertsOf(DOCENTE).get(0);
        assertEquals(GovernanceEventType.CURSO_SIN_CALIBRACION, forDocente.getEventType());
        assertEquals(GovernanceSeverity.ADVERTENCIA, forDocente.getSeverity());
        assertEquals(GovernanceRecipientType.DOCENTE, forDocente.getRecipientType());
        assertEquals("/admin/ia-governance/calibration/" + COURSE, forDocente.getTargetUrl(),
                "the alert must link to the calibration console of the course");
        assertTrue(alertsOf(ADMIN).isEmpty(), "no account outside the course is alerted");

        HttpResponse<String> bell = myAlerts(DOCENTE, "PROFESSOR");
        assertEquals(200, bell.statusCode());
        assertTrue(bell.body().contains("CURSO_SIN_CALIBRACION"));
        assertTrue(bell.body().contains("/admin/ia-governance/calibration/" + COURSE));
    }

    @Test
    @DisplayName("Escenario 2: el docente calibra antes de la ventana y la alerta se suprime")
    void scenarioTwoApprovalBeforeTheWindowSuppressesTheAlert() {
        Instant tenDaysBefore = MARCH_15.minusSeconds(86400L * 10);
        givenDraftCourseStartingAt(MARCH_15);

        projectionService.recordCalibrationStatus(Organizations.ORG_A, COURSE, CalibrationStatus.APROBADA, DOCENTE,
                tenDaysBefore.plusSeconds(86400L * 2));

        PreventiveScanSummary summary = scanner.scan(MARCH_8_DAWN);

        assertEquals(0, summary.reviewedCourses(), "an approved calibration leaves nothing to review");
        assertEquals(0, summary.raisedAlerts());
        assertTrue(alertRepository.findAll().isEmpty(), "no warning may reach the docente");
        assertTrue(calibrationRepository.findById(COURSE).orElseThrow().isApproved());
    }

    @Test
    @DisplayName("Escenario 3: desvío de 8.2 puntos sobre una tolerancia de 5 puntos alerta de inmediato")
    void scenarioThreeDeviationAboveThresholdAlertsImmediately() throws Exception {
        projectionService.projectCourse(Organizations.ORG_A, COURSE,
                new CourseProjection(ProjectedCourseStatus.ACTIVE, MARCH_15, DOCENTE), MARCH_15);

        HttpResponse<String> response = reportDeviation(8.2);

        assertEquals(200, response.statusCode());
        assertEquals(1, alertRepository.findAll().size(), "only the docente titular is alerted");

        IaGovernanceAlert forDocente = alertsOf(DOCENTE).get(0);
        assertEquals(GovernanceEventType.DESVIO_RECALIBRACION, forDocente.getEventType());
        assertEquals(GovernanceSeverity.CRITICA, forDocente.getSeverity());
        assertEquals(8.2, forDocente.getDeviationMetric(), "the alert states the exact measured deviation");

        assertEquals(8.2, calibrationRepository.findById(COURSE).orElseThrow().getLastDeviationScore());
        assertTrue(myAlerts(DOCENTE, "PROFESSOR").body().contains("8.2"));
    }

    @Test
    @DisplayName("Escenario 3 (contraparte): un desvío dentro de la tolerancia no genera incidente")
    void aDeviationInsideToleranceIsRecordedButRaisesNoIncident() throws Exception {
        projectionService.projectCourse(Organizations.ORG_A, COURSE,
                new CourseProjection(ProjectedCourseStatus.ACTIVE, MARCH_15, DOCENTE), MARCH_15);

        assertEquals(200, reportDeviation(3.4).statusCode());

        assertTrue(alertRepository.findAll().isEmpty(), "3.4% is inside the 5% tolerance");
        assertEquals(3.4, calibrationRepository.findById(COURSE).orElseThrow().getLastDeviationScore(),
                "the measurement is still recorded for the governance console");
    }

    @Test
    @DisplayName("Extra: a 48 horas del inicio el aviso escala a crítico sin pisar la advertencia")
    void theNoticeEscalatesToCriticalInsideTheFortyEightHourWindow() {
        givenDraftCourseStartingAt(MARCH_15);

        scanner.scan(MARCH_8_DAWN);
        PreventiveScanSummary critical = scanner.scan(Instant.parse("2026-03-13T05:30:00Z"));

        assertEquals(1, critical.raisedAlerts());
        assertEquals(2, alertRepository.findAll().size());
        assertEquals(1, alertRepository.findAll().stream()
                .filter(alert -> alert.getSeverity() == GovernanceSeverity.CRITICA).count());
    }

    @Test
    @DisplayName("Escenario 3 por Kafka: el evento del dominio LLM produce la alerta una sola vez")
    void theCalibrationEventRaisesTheAlertAndARedeliveryDoesNot() {
        projectionService.projectCourse(Organizations.ORG_A, COURSE,
                new CourseProjection(ProjectedCourseStatus.ACTIVE, MARCH_15, DOCENTE), MARCH_15);
        UUID eventId = UUID.randomUUID();
        String event = "{\"event_id\":\"" + eventId + "\",\"event_type\":\"CALIBRATION_SUSPENDED\","
                + "\"event_version\":1,\"timestamp\":\"2026-03-20T03:00:00Z\",\"producer\":\"tema-07-llm\","
                + "\"organization_id\":\"" + Organizations.ORG_A + "\",\"payload\":{\"course_id\":\"" + COURSE + "\",\"deviation_metric\":8.2}}";

        calibrationListener.onCalibrationEvent(event, () -> { });
        calibrationListener.onCalibrationEvent(event, () -> { });

        assertEquals(1, alertRepository.findAll().size(),
                "the docente once, even though the event arrived twice");
        assertEquals(8.2, alertsOf(DOCENTE).get(0).getDeviationMetric());
        assertEquals(eventId, alertsOf(DOCENTE).get(0).getSourceEventId());
    }

    @Test
    @DisplayName("CA3: abrir la alerta la marca como leída")
    void openingAnAlertMarksItAsRead() throws Exception {
        givenDraftCourseStartingAt(MARCH_15);
        scanner.scan(MARCH_8_DAWN);
        UUID alertId = alertsOf(DOCENTE).get(0).getId();

        HttpResponse<String> response = send(HttpRequest.newBuilder(
                        URI.create("http://localhost:" + port + "/api/notifications/ia-governance/alerts/" + alertId + "/read"))
                .method("PATCH", HttpRequest.BodyPublishers.noBody()), user(DOCENTE, "PROFESSOR"));

        assertEquals(204, response.statusCode());
        assertTrue(alertRepository.findById(alertId).orElseThrow().isRead());
    }

    @Test
    @DisplayName("Seguridad: un alumno no ve las alertas de gobernanza")
    void anAlumnoNeverSeesGovernanceAlerts() throws Exception {
        givenDraftCourseStartingAt(MARCH_15);
        scanner.scan(MARCH_8_DAWN);

        assertEquals(403, myAlerts(UUID.randomUUID(), "STUDENT").statusCode());
    }

    @Test
    @DisplayName("Visibilidad: el ADMIN ve las alertas de todos los cursos")
    void theAdminHasGlobalVisibility() throws Exception {
        givenDraftCourseStartingAt(MARCH_15);
        scanner.scan(MARCH_8_DAWN);

        HttpResponse<String> response = myAlerts(ADMIN, "ADMIN");

        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains(DOCENTE.toString()),
                "the admin console must show the alert addressed to the docente too");
    }
}
