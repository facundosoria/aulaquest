package com.utn.socialnotifications.notifications.templates.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.common.security.IdentityHeaders;
import com.utn.socialnotifications.notifications.templates.model.NotificationTemplate;
import com.utn.socialnotifications.notifications.templates.model.TemplateStatus;
import com.utn.socialnotifications.notifications.templates.model.VariableType;
import com.utn.socialnotifications.notifications.templates.repository.NotificationTemplateRepository;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * G02-T08 acceptance: internal render endpoint requires a service identity.
 * Calls from anonymous users return 401, calls from user principals (even ADMIN) return 403,
 * and calls from microservice principals return 200.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@SuppressWarnings("PMD.CommentSize")
class NotificationRenderInternalSecurityTest {

    private static final String PATH = "/api/notifications/internal/render";
    private static final String EVENT = "RENDER_INTERNAL_SECURITY";

    private final HttpClient client = HttpClient.newHttpClient();

    @LocalServerPort
    private int port;

    @Autowired
    private NotificationTemplateRepository templateRepository;

    @BeforeEach
    void setupTemplate() {
        NotificationTemplate template = NotificationTemplate.builder()
                .templateId("TPL_RENDER_SEC")
                .version(1)
                .eventType(EVENT)
                .titleTemplate("Hola {{nombre_usuario}}")
                .bodyTemplate("Tienes {{puntos}} puntos")
                .requiredVariables(List.of("nombre_usuario"))
                .fallbackValues(Map.of("puntos", "0"))
                .variableTypes(Map.of("puntos", VariableType.NUMBER))
                .status(TemplateStatus.APROBADA)
                .updatedAt(Instant.now())
                .updatedByAdminId("admin-1")
                .build();
        templateRepository.save(template);
    }

    private HttpResponse<String> postRender(final Map<String, String> headers, final String body)
            throws IOException, InterruptedException {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + PATH))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body));
        headers.forEach(builder::header);
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static Map<String, String> user(final String roles) {
        return Map.of(
                IdentityHeaders.PRINCIPAL_TYPE, "user",
                IdentityHeaders.USER_ID, "user-1",
                IdentityHeaders.USER_ROLES, roles
        );
    }

    private static Map<String, String> service() {
        return Map.of(
                IdentityHeaders.PRINCIPAL_TYPE, "service",
                IdentityHeaders.SERVICE_ID, "courses-service",
                IdentityHeaders.SERVICE_SCOPES, "notifications.render"
        );
    }

    @Test
    void rejectsAnonymousRequests() throws Exception {
        String body = "{\"event_type\":\"" + EVENT + "\",\"payload\":{\"nombre_usuario\":\"Juan\"}}";
        HttpResponse<String> response = postRender(Map.of(), body);
        assertEquals(401, response.statusCode());
    }

    @Test
    void rejectsUserWithStudentRole() throws Exception {
        String body = "{\"event_type\":\"" + EVENT + "\",\"payload\":{\"nombre_usuario\":\"Juan\"}}";
        HttpResponse<String> response = postRender(user("STUDENT"), body);
        assertEquals(403, response.statusCode());
    }

    @Test
    void rejectsUserEvenWithAdminRole() throws Exception {
        String body = "{\"event_type\":\"" + EVENT + "\",\"payload\":{\"nombre_usuario\":\"Juan\"}}";
        HttpResponse<String> response = postRender(user("ADMIN"), body);
        assertEquals(403, response.statusCode());
    }

    @Test
    void allowsServiceCallerAndRendersSuccessfully() throws Exception {
        String body = "{\"event_type\":\"" + EVENT + "\",\"payload\":{\"nombre_usuario\":\"Juan\",\"puntos\":42}}";
        HttpResponse<String> response = postRender(service(), body);
        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("\"template_found\":true"));
        assertTrue(response.body().contains("Hola Juan"));
        assertTrue(response.body().contains("Tienes 42 puntos"));
    }

    @Test
    void allowsServiceCallerWhenTemplateNotFound() throws Exception {
        String body = "{\"event_type\":\"EVENTO_INEXISTENTE\",\"payload\":{}}";
        HttpResponse<String> response = postRender(service(), body);
        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("\"template_found\":false"));
    }
}
