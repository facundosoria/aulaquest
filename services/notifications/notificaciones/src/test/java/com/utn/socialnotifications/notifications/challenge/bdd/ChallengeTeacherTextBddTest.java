package com.utn.socialnotifications.notifications.challenge.bdd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.directory.DirectoryBatchEntry;
import com.utn.socialnotifications.chat.directory.UserDirectoryService;
import com.utn.socialnotifications.common.security.IdentityHeaders;
import com.utn.socialnotifications.notifications.iagovernance.model.CalibrationStatus;
import com.utn.socialnotifications.notifications.iagovernance.model.CourseIaCalibration;
import com.utn.socialnotifications.notifications.iagovernance.model.CourseProjection;
import com.utn.socialnotifications.notifications.iagovernance.model.ProjectedCourseStatus;
import com.utn.socialnotifications.notifications.iagovernance.repository.CourseIaCalibrationRepository;
import com.utn.socialnotifications.support.Organizations;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.UUID;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * BDD of Tamara's slice of HU #74 (T#1137): the behaviors the backend already has.
 *
 * <p>Each scenario goes through HTTP. The frontend end-to-end stays with the front repo.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ChallengeTeacherTextBddTest {

    /** Custom-text cap the preview counter reports. */
    private static final int CUSTOM_TEXT_MAX = 300;

    /** One character past the cap. The preview rejects it. */
    private static final int OVER_THE_CAP = 301;

    private final HttpClient client = HttpClient.newHttpClient();

    @LocalServerPort
    private int port;

    @MockitoBean
    private UserDirectoryService userDirectoryService;

    @BeforeEach
    void allowSyntheticIntegrationTestUsers() {
        when(userDirectoryService.byIds(anyList(), any())).thenAnswer(invocation -> {
            List<UUID> ids = invocation.getArgument(0);
            return ids.stream().map(id -> new DirectoryBatchEntry(id, true, "Test", "User", "STUDENT", "ACTIVE"))
                    .toList();
        });
    }

    @Autowired
    private CourseIaCalibrationRepository calibrationRepository;

    @Test
    @DisplayName("Escenario: un alumno no publica en nombre del docente y la campana queda vacía")
    void anotherUserCannotPublishOnBehalfOfTheDocente() throws Exception {
        UUID studentId = UUID.randomUUID();
        UUID docenteId = UUID.randomUUID();
        UUID comisionId = UUID.randomUUID();
        calibrationRepository.save(titular(comisionId, docenteId));

        HttpResponse<String> response = publish(studentId, docenteId, comisionId, UUID.randomUUID(),
                UUID.randomUUID(), "Hola", "STUDENT");

        assertEquals(403, response.statusCode(), response.body());
        HttpResponse<String> bell = get("/api/notifications", studentId);
        assertEquals(200, bell.statusCode(), bell.body());
        assertTrue(bell.body().contains("\"total\":0"));
    }

    @Test
    @DisplayName("Escenario: el docente que no es titular de la comisión no publica")
    void docenteWhoIsNotTheTitularIsRejected() throws Exception {
        UUID studentId = UUID.randomUUID();
        UUID docenteId = UUID.randomUUID();
        UUID comisionId = UUID.randomUUID();
        calibrationRepository.save(titular(comisionId, UUID.randomUUID()));

        HttpResponse<String> response = publish(studentId, docenteId, comisionId, UUID.randomUUID(),
                docenteId, "Hola");

        assertEquals(403, response.statusCode(), response.body());
    }

    @Test
    @DisplayName("Escenario: el alumno abre la campana y el texto conserva el & y el deep link")
    void studentBellKeepsTheAmpersandTheDeepLinkAndTheUnreadBadge() throws Exception {
        UUID studentId = UUID.randomUUID();
        UUID docenteId = UUID.randomUUID();
        UUID comisionId = UUID.randomUUID();
        UUID desafioId = UUID.randomUUID();
        calibrationRepository.save(titular(comisionId, docenteId));

        HttpResponse<String> published = publish(studentId, docenteId, comisionId, desafioId, docenteId,
                "Ojo con A & B");
        assertEquals(200, published.statusCode(), published.body());

        HttpResponse<String> bell = get("/api/notifications", studentId);
        assertEquals(200, bell.statusCode(), bell.body());
        assertTrue(bell.body().contains("TP & Algoritmos"));
        assertTrue(bell.body().contains("Ojo con A & B"));
        assertFalse(bell.body().contains("&amp;"));
        assertTrue(bell.body().contains("/comisiones/" + comisionId + "/desafios/" + desafioId));

        HttpResponse<String> unread = get("/api/notifications/unread-count", studentId);
        assertEquals(200, unread.statusCode(), unread.body());
        assertTrue(unread.body().contains("\"count\":1"));
    }

    @Test
    @DisplayName("Escenario: la vista previa cuenta hasta 300 y rechaza lo que se pasa")
    void previewCountsThreeHundredAndRejectsOneMore() throws Exception {
        UUID docenteId = UUID.randomUUID();
        UUID comisionId = UUID.randomUUID();
        UUID desafioId = UUID.randomUUID();
        calibrationRepository.save(titular(comisionId, docenteId));

        HttpResponse<String> atTheCap = post(
                "/api/notifications/docente/desafios/" + desafioId + "/preview",
                body(docenteId, comisionId, "M".repeat(CUSTOM_TEXT_MAX), UUID.randomUUID()),
                docenteId);
        assertEquals(200, atTheCap.statusCode(), atTheCap.body());
        assertTrue(atTheCap.body().contains("\"custom_text_length\":" + CUSTOM_TEXT_MAX));
        assertTrue(atTheCap.body().contains("\"custom_text_max\":" + CUSTOM_TEXT_MAX));

        HttpResponse<String> overTheCap = post(
                "/api/notifications/docente/desafios/" + desafioId + "/preview",
                body(docenteId, comisionId, "M".repeat(OVER_THE_CAP), UUID.randomUUID()),
                docenteId);
        assertEquals(400, overTheCap.statusCode(), overTheCap.body());
    }

    private HttpResponse<String> publish(final UUID studentId, final UUID docenteId, final UUID comisionId,
                                         final UUID desafioId, final UUID callerId, final String customText)
            throws IOException, InterruptedException {
        return publish(studentId, docenteId, comisionId, desafioId, callerId, customText, "PROFESSOR");
    }

    private HttpResponse<String> publish(final UUID studentId, final UUID docenteId, final UUID comisionId,
                                         final UUID desafioId, final UUID callerId, final String customText,
                                         final String role)
            throws IOException, InterruptedException {
        return post("/api/notifications/docente/desafios/" + desafioId + "/publish",
                body(docenteId, comisionId, customText, studentId), callerId, role);
    }

    private HttpResponse<String> post(final String path, final String json, final UUID callerId)
            throws IOException, InterruptedException {
        return post(path, json, callerId, "PROFESSOR");
    }

    private HttpResponse<String> post(final String path, final String json, final UUID callerId, final String role)
            throws IOException, InterruptedException {
        HttpRequest request = request(path, callerId, role).POST(HttpRequest.BodyPublishers.ofString(json)).build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> get(final String path, final UUID callerId) throws IOException, InterruptedException {
        return client.send(request(path, callerId, "PROFESSOR").GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest.Builder request(final String path, final UUID callerId, final String role) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, callerId.toString())
                .header(IdentityHeaders.USER_ROLES, role)
                .header(IdentityHeaders.ORGANIZATION_ID, Organizations.ORG_A.toString());
    }

    private static String body(final UUID docenteId, final UUID comisionId, final String customText,
                               final UUID studentId) {
        return """
                {
                  "docente_id": "%s",
                  "comision_id": "%s",
                  "title": "TP & Algoritmos",
                  "due_date": "2026-10-01T23:59:00Z",
                  "custom_notification_text": "%s",
                  "student_user_ids": ["%s"]
                }
                """.formatted(docenteId, comisionId, customText, studentId);
    }

    private static CourseIaCalibration titular(final UUID comisionId, final UUID docenteId) {
        return new CourseIaCalibration(Organizations.ORG_A, comisionId, CalibrationStatus.NO_CALIBRADA, null, null,
                new CourseProjection(ProjectedCourseStatus.ACTIVE, Instant.parse("2026-03-01T00:00:00Z"), docenteId),
                Instant.parse("2026-03-01T00:00:00Z"));
    }
}
