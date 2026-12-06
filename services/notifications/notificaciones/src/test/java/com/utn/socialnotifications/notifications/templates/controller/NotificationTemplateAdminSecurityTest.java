package com.utn.socialnotifications.notifications.templates.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.utn.socialnotifications.common.security.IdentityHeaders;
import com.utn.socialnotifications.notifications.templates.repository.NotificationTemplateJpaRepository;
import com.utn.socialnotifications.support.Organizations;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * G02-T09 acceptance: the admin template endpoints require an end user holding the ADMIN role.
 * Requests are authenticated by {@code GatewayIdentityFilter} from the gateway headers.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "app.notifications.recipients.admin-user-ids=22222222-2222-4222-8222-222222222222")
@SuppressWarnings("PMD.CommentSize")
class NotificationTemplateAdminSecurityTest {

    private static final String PLATFORM_ADMIN_ID = "22222222-2222-4222-8222-222222222222";
    private static final String USER_ID = PLATFORM_ADMIN_ID;
    private static final String EVENT = "DESAFIO_RECORDATORIO_24H";
    private static final String PATH = "/api/notifications/admin/notification-templates";
    private static final String BODY = "{\"template_id\":\"TPL_SEC\",\"event_type\":\"" + EVENT + "\","
            + "\"title_template\":\"Título\",\"body_template\":\"Hola {{nombre_usuario}}\","
            + "\"required_variables\":[\"nombre_usuario\"],\"fallback_values\":{},\"variable_types\":{}}";

    private final HttpClient client = HttpClient.newHttpClient();

    @LocalServerPort
    private int port;

    @Autowired
    private NotificationTemplateJpaRepository jpaRepository;

    @BeforeEach
    void cleanTable() {
        jpaRepository.deleteAll();
    }

    private HttpResponse<String> postCreate(final Map<String, String> headers) throws IOException, InterruptedException {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + PATH))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(BODY));
        headers.forEach(builder::header);
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> list(final Map<String, String> headers) throws IOException, InterruptedException {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + PATH)).GET();
        headers.forEach(builder::header);
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static Map<String, String> user(final String roles) {
        return Map.of(IdentityHeaders.PRINCIPAL_TYPE, "user", IdentityHeaders.USER_ID, USER_ID,
                IdentityHeaders.USER_ROLES, roles);
    }

    @Test
    void rejectsAnonymousRequests() throws Exception {
        assertEquals(401, postCreate(Map.of()).statusCode());
        assertEquals(0, jpaRepository.count());
    }

    @Test
    void rejectsAUserWithoutTheAdminRole() throws Exception {
        assertEquals(403, postCreate(user("STUDENT")).statusCode());
        assertEquals(0, jpaRepository.count());
    }

    @Test
    void rejectsAServiceToken() throws Exception {
        Map<String, String> service = Map.of(IdentityHeaders.PRINCIPAL_TYPE, "service",
                IdentityHeaders.SERVICE_ID, "ms-1", IdentityHeaders.SERVICE_SCOPES, "MS");
        assertEquals(403, postCreate(service).statusCode());
        assertEquals(0, jpaRepository.count());
    }

    @Test
    void allowsAnAdminToCreateATemplate() throws Exception {
        HttpResponse<String> response = postCreate(user("ADMIN"));
        assertEquals(201, response.statusCode());
        assertEquals(1, jpaRepository.count());
        assertEquals(USER_ID, jpaRepository.findAll().get(0).getUpdatedByAdminId());
    }

    @Test
    void allowsAnAdminToListTemplates() throws Exception {
        assertEquals(200, list(user("ADMIN")).statusCode());
    }

    @Test
    void organizationAdminCannotReadOrChangeTheGlobalTemplateCatalog() throws Exception {
        Map<String, String> organizationAdmin = new HashMap<>(user("ADMIN"));
        organizationAdmin.put(IdentityHeaders.ORGANIZATION_ID, Organizations.ORG_A.toString());

        assertEquals(403, list(organizationAdmin).statusCode());
        assertEquals(403, postCreate(organizationAdmin).statusCode());
        assertEquals(0, jpaRepository.count());
    }

    @Test
    void configuredPlatformAdminCanUseTheGlobalCatalogWithoutOrganization() throws Exception {
        Map<String, String> platformAdmin = new HashMap<>(user("ADMIN"));
        platformAdmin.put(IdentityHeaders.USER_ID, PLATFORM_ADMIN_ID);

        assertEquals(200, list(platformAdmin).statusCode());
    }

    @Test
    void configuredPlatformAdminActingInsideAnOrganizationCannotUseTheGlobalCatalog() throws Exception {
        Map<String, String> platformAdmin = new HashMap<>(user("ADMIN"));
        platformAdmin.put(IdentityHeaders.USER_ID, PLATFORM_ADMIN_ID);
        platformAdmin.put(IdentityHeaders.ORGANIZATION_ID, Organizations.ORG_A.toString());

        assertEquals(403, list(platformAdmin).statusCode());
    }
}
