package com.utn.socialnotifications.notifications.iagovernance.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.common.security.IdentityHeaders;
import com.utn.socialnotifications.notifications.iagovernance.model.GovernanceRecipientType;
import com.utn.socialnotifications.notifications.iagovernance.model.GovernanceSeverity;
import com.utn.socialnotifications.notifications.iagovernance.model.IaGovernanceAlert;
import com.utn.socialnotifications.notifications.iagovernance.repository.IaGovernanceAlertRepository;
import com.utn.socialnotifications.support.Organizations;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * End-to-end checks of the governance consultation API (G02 HU2/6, T05): who may read the alerts
 * and how much each role sees.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@SuppressWarnings("PMD.CommentSize")
class IaGovernanceAlertSecurityTest {

    private static final String PATH = "/api/notifications/ia-governance/alerts";
    private static final UUID DOCENTE = UUID.fromString("66666666-6666-6666-6666-666666666666");
    private static final UUID OTHER_DOCENTE = UUID.fromString("99999999-9999-9999-9999-999999999999");
    private static final UUID ADMIN = UUID.fromString("77777777-7777-7777-7777-777777777777");
    private static final UUID COURSE = UUID.fromString("55555555-5555-5555-5555-555555555555");
    private static final Instant WHEN = Instant.parse("2026-03-08T04:00:00Z");

    private final HttpClient client = HttpClient.newHttpClient();

    @LocalServerPort
    private int port;

    @Autowired
    private IaGovernanceAlertRepository alertRepository;

    @BeforeEach
    void seedAlerts() {
        alertRepository.deleteAll();
        alertRepository.save(IaGovernanceAlert.forMissingCalibration(
                DOCENTE, GovernanceRecipientType.DOCENTE, COURSE, GovernanceSeverity.ADVERTENCIA, WHEN).inOrganization(Organizations.ORG_A));
        alertRepository.save(IaGovernanceAlert.forDeviation(
                OTHER_DOCENTE, GovernanceRecipientType.DOCENTE, UUID.randomUUID(), 8.2, WHEN).inOrganization(Organizations.ORG_A));
        alertRepository.save(IaGovernanceAlert.forDeviation(
                ADMIN, GovernanceRecipientType.ADMIN, COURSE, 8.2, WHEN).inOrganization(Organizations.ORG_A));
    }

    private static Map<String, String> user(final UUID userId, final String roles) {
        return userIn(Organizations.ORG_A, userId, roles);
    }

    private static Map<String, String> userIn(final UUID organizationId, final UUID userId, final String roles) {
        return Map.of(IdentityHeaders.PRINCIPAL_TYPE, "user",
                IdentityHeaders.USER_ID, userId.toString(),
                IdentityHeaders.USER_ROLES, roles,
                IdentityHeaders.ORGANIZATION_ID, organizationId.toString());
    }

    private HttpResponse<String> get(final String path, final Map<String, String> headers)
            throws IOException, InterruptedException {
        HttpRequest.Builder builder = HttpRequest.newBuilder(
                URI.create("http://localhost:" + port + path)).GET();
        headers.forEach(builder::header);
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> patchRead(final UUID alertId, final Map<String, String> headers)
            throws IOException, InterruptedException {
        HttpRequest.Builder builder = HttpRequest.newBuilder(
                        URI.create("http://localhost:" + port + PATH + "/" + alertId + "/read"))
                .method("PATCH", HttpRequest.BodyPublishers.noBody());
        headers.forEach(builder::header);
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void rejectsAnonymousRequests() throws Exception {
        assertEquals(401, get(PATH, Map.of()).statusCode());
    }

    @Test
    void rejectsAnAlumno() throws Exception {
        assertEquals(403, get(PATH, user(UUID.randomUUID(), "STUDENT")).statusCode());
    }

    @Test
    void rejectsAServiceToken() throws Exception {
        assertEquals(403, get(PATH, Map.of(IdentityHeaders.PRINCIPAL_TYPE, "service",
                IdentityHeaders.SERVICE_ID, "some-service",
                IdentityHeaders.SERVICE_SCOPES, "MS")).statusCode());
    }

    @Test
    void aDocenteOnlySeesTheirOwnAlerts() throws Exception {
        HttpResponse<String> response = get(PATH, user(DOCENTE, "PROFESSOR"));

        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains(DOCENTE.toString()));
        assertFalse(response.body().contains(OTHER_DOCENTE.toString()));
    }

    @Test
    void anAdminSeesEveryAlert() throws Exception {
        HttpResponse<String> response = get(PATH, user(ADMIN, "ADMIN"));

        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains(DOCENTE.toString()));
        assertTrue(response.body().contains(OTHER_DOCENTE.toString()));
    }

    @Test
    void theResponseCarriesTheDeepLinkAndTheSeverity() throws Exception {
        HttpResponse<String> response = get(PATH, user(DOCENTE, "PROFESSOR"));

        assertTrue(response.body().contains("/admin/ia-governance/calibration/" + COURSE));
        assertTrue(response.body().contains("ADVERTENCIA"));
    }

    @Test
    void anAdminOfAnotherOrganizationSeesNoneOfTheAlertsOfTup() throws Exception {
        HttpResponse<String> response = get(PATH, userIn(Organizations.ORG_B, ADMIN, "ADMIN"));

        assertEquals(200, response.statusCode());
        assertFalse(response.body().contains(COURSE.toString()));
    }

    @Test
    void anAdminOfAnotherOrganizationCannotMarkAnAlertOfTupAsRead() throws Exception {
        UUID tupAlert = alertRepository.findByOrganizationIdAndRecipientIdOrderByCreatedAtDesc(
                Organizations.ORG_A, DOCENTE, org.springframework.data.domain.PageRequest.of(0, 1))
                .getContent().get(0).getId();

        assertEquals(404, patchRead(tupAlert, userIn(Organizations.ORG_B, ADMIN, "ADMIN")).statusCode());
        assertFalse(alertRepository.findById(tupAlert).orElseThrow().isRead());
    }

    @Test
    void aCallerWithoutOrganizationContextGetsNotFound() throws Exception {
        Map<String, String> withoutOrganization = Map.of(IdentityHeaders.PRINCIPAL_TYPE, "user",
                IdentityHeaders.USER_ID, ADMIN.toString(), IdentityHeaders.USER_ROLES, "ADMIN");

        assertEquals(404, get(PATH, withoutOrganization).statusCode());
    }

    @Test
    void aDocenteMarksTheirOwnAlertAsRead() throws Exception {
        UUID alertId = alertRepository.findByOrganizationIdAndRecipientIdOrderByCreatedAtDesc(
                Organizations.ORG_A, DOCENTE, org.springframework.data.domain.PageRequest.of(0, 1))
                .getContent().get(0).getId();

        assertEquals(204, patchRead(alertId, user(DOCENTE, "PROFESSOR")).statusCode());
        assertTrue(alertRepository.findById(alertId).orElseThrow().isRead());
    }

    @Test
    void aDocenteCannotMarkSomebodyElseAlertAsRead() throws Exception {
        UUID foreignAlert = alertRepository.findByOrganizationIdAndRecipientIdOrderByCreatedAtDesc(
                Organizations.ORG_A, OTHER_DOCENTE, org.springframework.data.domain.PageRequest.of(0, 1))
                .getContent().get(0).getId();

        assertEquals(404, patchRead(foreignAlert, user(DOCENTE, "PROFESSOR")).statusCode());
        assertFalse(alertRepository.findById(foreignAlert).orElseThrow().isRead());
    }

    @Test
    void anAdminMayFilterByCourse() throws Exception {
        HttpResponse<String> response = get(PATH + "?course_id=" + COURSE, user(ADMIN, "ADMIN"));

        assertEquals(200, response.statusCode());
        assertFalse(response.body().contains(OTHER_DOCENTE.toString()));
    }

    @Test
    void theCourseFilterTravelsInSnakeCase() throws Exception {
        // Jackson rewrites JSON bodies, not query strings, so this parameter carries its own
        // casing and the console sends it as course_id. Binding courseId instead left it unmatched
        // and answered unfiltered, which looks like a filter that silently does nothing.
        HttpResponse<String> snakeCase = get(PATH + "?course_id=" + UUID.randomUUID(), user(ADMIN, "ADMIN"));
        HttpResponse<String> camelCase = get(PATH + "?courseId=" + UUID.randomUUID(), user(ADMIN, "ADMIN"));

        assertEquals(200, snakeCase.statusCode());
        assertTrue(snakeCase.body().contains("\"total\":0"),
                "a course nobody was alerted about must come back empty");
        assertEquals(200, camelCase.statusCode());
        assertFalse(camelCase.body().contains("\"total\":0"),
                "the old name is not a filter any more; it must not be read as one");
    }
}
