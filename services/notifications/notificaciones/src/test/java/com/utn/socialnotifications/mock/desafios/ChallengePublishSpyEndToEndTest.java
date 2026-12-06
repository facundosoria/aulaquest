package com.utn.socialnotifications.mock.desafios;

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
import com.utn.socialnotifications.notifications.model.UserNotification;
import com.utn.socialnotifications.notifications.repository.UserNotificationRepository;
import com.utn.socialnotifications.support.Organizations;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * HU2/5 #1137: the three publish texts go through the spy and land in the bell history.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ChallengePublishSpyEndToEndTest {

    private static final String TITLE = "TP integrador";

    private final HttpClient client = HttpClient.newHttpClient();

    @LocalServerPort
    private int port;

    @Autowired
    private UserNotificationRepository userNotificationRepository;

    @Autowired
    private CourseIaCalibrationRepository calibrationRepository;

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

    @Test
    void customTextIsComposedWithTitleAndDueDate() throws Exception {
        UUID studentId = UUID.randomUUID();

        publish(studentId, "Presten atencion al punto 3");

        String body = savedBody(studentId);
        assertTrue(body.contains("Presten atencion al punto 3"));
        assertTrue(body.contains(TITLE));
        assertTrue(body.contains("(Vence: 01/10/2026 23:59)"));
        assertFalse(body.contains("<"));
    }

    @Test
    void blankCustomTextUsesTheDefaultTemplate() throws Exception {
        UUID studentId = UUID.randomUUID();

        publish(studentId, "   ");

        String body = savedBody(studentId);
        assertTrue(body.startsWith("Nuevo desafío: " + TITLE));
        assertTrue(body.contains("Fecha límite: 01/10/2026 23:59"));
    }

    @Test
    void htmlOnlyCustomTextUsesTheDefaultTemplate() throws Exception {
        UUID studentId = UUID.randomUUID();

        publish(studentId, "<script>alert(1)</script>");

        String body = savedBody(studentId);
        assertTrue(body.startsWith("Nuevo desafío: " + TITLE));
        assertFalse(body.contains("<script>"));
        assertFalse(body.contains("alert"));
    }

    @Test
    void anotherUserCannotPublishOnBehalfOfTheDocente() throws Exception {
        UUID studentId = UUID.randomUUID();

        HttpResponse<String> response = send(studentId, "Hola", UUID.randomUUID(), UUID.randomUUID(), false);

        assertEquals(403, response.statusCode(), response.body());
        assertEquals(0, userNotificationRepository.findByUserIdOrderByCreatedAtDesc(
                studentId, PageRequest.of(0, 20)).getTotalElements());
    }

    private void publish(final UUID studentId, final String customText) throws IOException, InterruptedException {
        UUID docenteId = UUID.randomUUID();

        HttpResponse<String> response = send(studentId, customText, docenteId, docenteId, true);

        assertEquals(200, response.statusCode(), response.body());
        assertTrue(response.body().contains("\"notified_count\":1"));
    }

    @Test
    void docenteWhoIsNotTitularOfTheComisionIsRejected() throws Exception {
        UUID studentId = UUID.randomUUID();
        UUID docenteId = UUID.randomUUID();

        HttpResponse<String> response = send(studentId, "Hola", docenteId, docenteId, false);

        assertEquals(403, response.statusCode(), response.body());
    }

    @Test
    void previewReturnsTheDeepLinkAndKeepsAnAmpersand() throws Exception {
        UUID studentId = UUID.randomUUID();
        UUID docenteId = UUID.randomUUID();
        UUID desafioId = UUID.randomUUID();
        UUID comisionId = UUID.randomUUID();
        calibrationRepository.save(titular(comisionId, docenteId));

        String json = body(docenteId, comisionId, "TP & Algoritmos", "Ojo con A & B", studentId);
        HttpResponse<String> response = post("/api/notifications/docente/desafios/" + desafioId + "/preview",
                json, docenteId);

        assertEquals(200, response.statusCode(), response.body());
        assertTrue(response.body().contains("TP & Algoritmos"));
        assertTrue(response.body().contains("Ojo con A & B"));
        assertFalse(response.body().contains("&amp;"));
        assertTrue(response.body().contains("/comisiones/" + comisionId + "/desafios/" + desafioId));
        assertTrue(response.body().contains("\"custom_text_max\":300"));
    }

    private HttpResponse<String> send(final UUID studentId, final String customText, final UUID docenteId,
                                      final UUID callerId, final boolean titular)
            throws IOException, InterruptedException {
        UUID desafioId = UUID.randomUUID();
        UUID comisionId = UUID.randomUUID();
        if (titular) {
            calibrationRepository.save(titular(comisionId, docenteId));
        }
        return post("/api/notifications/docente/desafios/" + desafioId + "/publish",
                body(docenteId, comisionId, TITLE, customText, studentId), callerId);
    }

    private HttpResponse<String> post(final String path, final String json, final UUID callerId)
            throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, callerId.toString())
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                .header(IdentityHeaders.ORGANIZATION_ID, Organizations.ORG_A.toString())
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private static String body(final UUID docenteId, final UUID comisionId, final String title,
                               final String customText, final UUID studentId) {
        return """
                {
                  "docente_id": "%s",
                  "comision_id": "%s",
                  "title": "%s",
                  "due_date": "2026-10-01T23:59:00Z",
                  "custom_notification_text": "%s",
                  "student_user_ids": ["%s"]
                }
                """.formatted(docenteId, comisionId, title, customText, studentId);
    }

    private static CourseIaCalibration titular(final UUID comisionId, final UUID docenteId) {
        return new CourseIaCalibration(Organizations.ORG_A, comisionId, CalibrationStatus.NO_CALIBRADA, null, null,
                new CourseProjection(ProjectedCourseStatus.ACTIVE, Instant.parse("2026-03-01T00:00:00Z"), docenteId),
                Instant.parse("2026-03-01T00:00:00Z"));
    }

    private String savedBody(final UUID studentId) {
        Page<UserNotification> page = userNotificationRepository.findByUserIdOrderByCreatedAtDesc(
                studentId, PageRequest.of(0, 20));
        assertEquals(1, page.getTotalElements());
        UserNotification notification = page.getContent().get(0);
        assertTrue(notification.getTargetUrl().contains("/desafios/"));
        return notification.getBody();
    }
}
