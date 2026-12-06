package com.utn.socialnotifications.notifications.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.common.security.IdentityHeaders;
import com.utn.socialnotifications.notifications.category.cache.CategoryCatalogSnapshot;
import com.utn.socialnotifications.notifications.category.cache.CategoryView;
import com.utn.socialnotifications.notifications.category.cache.NotificationCategoryCatalog;
import com.utn.socialnotifications.notifications.model.NotificationOwner;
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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("HU-18 — Filtro de notificaciones por categoría Integration Suite")
class NotificationCategoryFilterIntegrationTest {

    private final HttpClient client = HttpClient.newHttpClient();

    @LocalServerPort
    private int port;

    @Autowired
    private UserNotificationRepository repository;

    @Autowired
    private NotificationCategoryCatalog categoryCatalog;

    @BeforeEach
    void setUpCatalog() {
        categoryCatalog.refresh(new CategoryCatalogSnapshot(List.of(
                new CategoryView("CHAT", "Mensajes", 10, true, false, "system", Instant.now(),
                        List.of("CHAT_MESSAGE_SENT", "CHAT_MESSAGE_REQUEST")),
                new CategoryView("MARKET", "Mercado", 20, true, false, "system", Instant.now(),
                        List.of("AUCTION_START", "NEW_TRADE_AVAILABLE")),
                new CategoryView("COURSES", "Cursos", 30, true, false, "system", Instant.now(),
                        List.of("COURSE_COHORT_ACTIVATED", "ACADEMIC_DATA_EXPIRING"))
        )));
    }

    @Test
    @DisplayName("Escenario 1 & 4: Filtrar por SUBASTAS devuelve solo subastas y excluye mensajes")
    void filterByAuctionsReturnsOnlyAuctions() throws Exception {
        UUID anaId = UUID.randomUUID();
        saveNotification(anaId, "CHAT_MESSAGE_REQUEST", "Nuevo mensaje de chat");
        saveNotification(anaId, "AUCTION_START", "Subasta iniciada #1");
        saveNotification(anaId, "AUCTION_START", "Subasta iniciada #2");

        HttpResponse<String> response = send("GET", "/api/notifications?category=SUBASTAS", anaId);
        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("\"total\":2"));
        assertTrue(response.body().contains("Subasta iniciada"));
        assertFalse(response.body().contains("Nuevo mensaje de chat"));
    }

    @Test
    @DisplayName("Escenario 2: Filtrar por categoría sin avisos devuelve lista vacía con 200")
    void filterByCategoryWithoutNotificationsReturnsEmptyList() throws Exception {
        UUID anaId = UUID.randomUUID();
        saveNotification(anaId, "CHAT_MESSAGE_REQUEST", "Mensaje");

        HttpResponse<String> response = send("GET", "/api/notifications?category=NOTAS", anaId);
        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("\"total\":0"));
        assertTrue(response.body().contains("\"items\":[]"));
    }

    @Test
    @DisplayName("Escenario 3: Categoría inválida OTRA responde 400 Bad Request")
    void invalidCategoryRespondsWith400() throws Exception {
        UUID anaId = UUID.randomUUID();

        HttpResponse<String> response = send("GET", "/api/notifications?category=OTRA", anaId);
        assertEquals(400, response.statusCode());
    }

    @Test
    @DisplayName("Escenario 5: Consulta sin parámetro category devuelve todas las categorías")
    void queryWithoutCategoryReturnsAllNotifications() throws Exception {
        UUID anaId = UUID.randomUUID();
        saveNotification(anaId, "CHAT_MESSAGE_REQUEST", "Mensaje 1");
        saveNotification(anaId, "AUCTION_START", "Subasta 1");

        HttpResponse<String> response = send("GET", "/api/notifications", anaId);
        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("\"total\":2"));
    }

    @Test
    @DisplayName("Aislamiento entre usuarios: Ana no ve las notificaciones de Beto")
    void userIsolationBetweenAnaAndBeto() throws Exception {
        UUID anaId = UUID.randomUUID();
        UUID betoId = UUID.randomUUID();
        saveNotification(anaId, "CHAT_MESSAGE_REQUEST", "Aviso de Ana");
        saveNotification(betoId, "CHAT_MESSAGE_REQUEST", "Aviso de Beto");

        HttpResponse<String> response = send("GET", "/api/notifications", anaId);
        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("Aviso de Ana"));
        assertFalse(response.body().contains("Aviso de Beto"));
    }

    @Test
    @DisplayName("Los mensajes de chat no aparecen en la campana, ni filtrando por MENSAJES ni en las categorías")
    void chatMessagesNeverReachTheBell() throws Exception {
        UUID anaId = UUID.randomUUID();
        saveNotification(anaId, "CHAT_MESSAGE_SENT", "Mensaje directo");
        saveNotification(anaId, "CHAT_MESSAGE_REQUEST", "Solicitud de mensaje");

        HttpResponse<String> messages = send("GET", "/api/notifications?category=MENSAJES", anaId);
        assertEquals(200, messages.statusCode());
        assertTrue(messages.body().contains("\"total\":1"), messages.body());
        assertTrue(messages.body().contains("Solicitud de mensaje"), messages.body());
        assertFalse(messages.body().contains("Mensaje directo"), messages.body());

        HttpResponse<String> categories = send("GET", "/api/notifications/categories", anaId);
        assertEquals(200, categories.statusCode());
        assertTrue(categories.body().contains("\"total\":1"), categories.body());
    }

    private UserNotification saveNotification(final UUID userId, final String type, final String title) {
        UserNotification notification = UserNotification.forEventScoped(
                UUID.randomUUID(),
                new NotificationOwner(userId, Organizations.ORG_A),
                title,
                "Cuerpo del aviso",
                "/dest/" + UUID.randomUUID(),
                Instant.now(),
                type
        );
        return repository.saveAndFlush(notification);
    }

    private HttpResponse<String> send(final String method, final String path, final UUID userId)
            throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, userId.toString())
                .header(IdentityHeaders.USER_ROLES, "USER")
                .header(IdentityHeaders.ORGANIZATION_ID, Organizations.ORG_A.toString())
                .method(method, HttpRequest.BodyPublishers.noBody())
                .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
