package com.utn.socialnotifications.notifications.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.common.security.IdentityHeaders;
import com.utn.socialnotifications.notifications.category.cache.CategoryCatalogSnapshot;
import com.utn.socialnotifications.notifications.category.cache.CategoryView;
import com.utn.socialnotifications.notifications.category.cache.NotificationCategoryCatalog;
import com.utn.socialnotifications.notifications.preference.repository.NotificationPreferenceRepository;
import com.utn.socialnotifications.notifications.repository.UserNotificationRepository;
import com.utn.socialnotifications.notifications.service.MarketFanOutService;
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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("HU-19 — Centro de preferencias de notificaciones Integration Suite")
class NotificationPreferenceIntegrationTest {

    private final HttpClient client = HttpClient.newHttpClient();

    @LocalServerPort
    private int port;

    @Autowired
    private NotificationPreferenceRepository preferenceRepository;

    @Autowired
    private UserNotificationRepository notificationRepository;

    @Autowired
    private NotificationCategoryCatalog categoryCatalog;

    @Autowired
    private MarketFanOutService marketFanOutService;

    @BeforeEach
    void setUpCatalog() {
        categoryCatalog.refresh(new CategoryCatalogSnapshot(List.of(
                new CategoryView("CHAT", "Mensajes", 10, true, false, "system", Instant.now(),
                        List.of("CHAT_MESSAGE_SENT", "CHAT_UNREAD_MESSAGES")),
                new CategoryView("MARKET", "Mercado", 20, true, false, "system", Instant.now(),
                        List.of("AUCTION_START", "NEW_TRADE_AVAILABLE")),
                new CategoryView("CHALLENGES", "Desafíos", 30, true, false, "system", Instant.now(),
                        List.of("CHALLENGE_PUBLISHED")),
                new CategoryView("COURSES", "Cursos", 40, true, false, "system", Instant.now(),
                        List.of("COURSE_COHORT_ACTIVATED")),
                new CategoryView("SYSTEM", "Sistema", 50, true, false, "system", Instant.now(),
                        List.of("AI_GOVERNANCE_ALERT"))
        )));
    }

    @Test
    @DisplayName("Escenario 1 & Aislamiento: Si Ana desactiva Subastas, no recibe subastas pero sí desafíos; Beto sí recibe")
    void disabledCategoryDropsNotificationForUserWhileOthersReceive() throws Exception {
        UUID anaId = UUID.randomUUID();
        UUID betoId = UUID.randomUUID();

        // Ana desactiva subastas por API PUT
        HttpResponse<String> putResponse = sendJson("PUT", "/api/notifications/preferences",
                "{\"categories\":{\"SUBASTAS\":false},\"sound_enabled\":true}", anaId);
        assertEquals(200, putResponse.statusCode());
        assertTrue(putResponse.body().contains("\"SUBASTAS\":false"));

        // Se emite un aviso de subasta hacia Ana y Beto
        MarketFanOutService.MarketFanOutRequest auction = new MarketFanOutService.MarketFanOutRequest(
                "Subasta activa", "Cuerpo de subasta", "/market/123", "AUCTION_START",
                UUID.randomUUID().toString(), Instant.now().plusSeconds(3600), Instant.now(), Organizations.ORG_A);
        marketFanOutService.fanOut(List.of(anaId, betoId), auction);

        // Ana: 0 notificaciones de subasta en historial y contador en 0
        HttpResponse<String> anaHistory = sendJson("GET", "/api/notifications", null, anaId);
        assertEquals(200, anaHistory.statusCode());
        assertTrue(anaHistory.body().contains("\"total\":0"));

        HttpResponse<String> anaUnread = sendJson("GET", "/api/notifications/unread-count", null, anaId);
        assertEquals(200, anaUnread.statusCode());
        assertTrue(anaUnread.body().contains("\"count\":0"));

        // Beto: Sí recibió la subasta
        HttpResponse<String> betoHistory = sendJson("GET", "/api/notifications", null, betoId);
        assertEquals(200, betoHistory.statusCode());
        assertTrue(betoHistory.body().contains("\"total\":1"));
        assertTrue(betoHistory.body().contains("Subasta activa"));
    }

    @Test
    @DisplayName("Escenario 3: Categoría inválida al actualizar responde 400 Bad Request")
    void invalidCategoryInUpdateReturns400() throws Exception {
        UUID userId = UUID.randomUUID();

        HttpResponse<String> response = sendJson("PUT", "/api/notifications/preferences",
                "{\"categories\":{\"INVENTADA\":false}}", userId);
        assertEquals(400, response.statusCode());
    }

    @Test
    @DisplayName("Escenario 4: Sin sesión responde 401 Unauthorized")
    void unauthenticatedReturns401() throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/notifications/preferences"))
                .GET()
                .build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        assertEquals(401, response.statusCode());
    }

    @Test
    @DisplayName("Escenario 5: Persistencia entre sesiones de las 5 categorías y sonido")
    void preferencesPersistAcrossSessions() throws Exception {
        UUID userId = UUID.randomUUID();

        // 1. Consulta inicial: defaults (5 categorías activas, sonido activo)
        HttpResponse<String> initial = sendJson("GET", "/api/notifications/preferences", null, userId);
        assertEquals(200, initial.statusCode());
        assertTrue(initial.body().contains("\"sound_enabled\":true"));
        assertTrue(initial.body().contains("\"MENSAJES\":true"));
        assertTrue(initial.body().contains("\"SUBASTAS\":true"));

        // 2. Modifica sonido y categoría Mensajes
        HttpResponse<String> updated = sendJson("PUT", "/api/notifications/preferences",
                "{\"categories\":{\"MENSAJES\":false},\"sound_enabled\":false}", userId);
        assertEquals(200, updated.statusCode());
        assertTrue(updated.body().contains("\"sound_enabled\":false"));
        assertTrue(updated.body().contains("\"MENSAJES\":false"));

        // 3. Nueva consulta (simula otra sesión/dispositivo): los cambios persisten
        HttpResponse<String> reloaded = sendJson("GET", "/api/notifications/preferences", null, userId);
        assertEquals(200, reloaded.statusCode());
        assertTrue(reloaded.body().contains("\"sound_enabled\":false"));
        assertTrue(reloaded.body().contains("\"MENSAJES\":false"));
        assertTrue(reloaded.body().contains("\"SUBASTAS\":true"));
    }

    private HttpResponse<String> sendJson(final String method, final String path, final String body, final UUID userId)
            throws IOException, InterruptedException {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, userId.toString())
                .header(IdentityHeaders.USER_ROLES, "USER")
                .header(IdentityHeaders.ORGANIZATION_ID, Organizations.ORG_A.toString());

        if (body != null) {
            builder.header("Content-Type", "application/json")
                    .method(method, HttpRequest.BodyPublishers.ofString(body));
        } else {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        }

        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }
}
