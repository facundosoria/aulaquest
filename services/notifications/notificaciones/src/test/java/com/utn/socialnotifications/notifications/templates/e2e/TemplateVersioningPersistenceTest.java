package com.utn.socialnotifications.notifications.templates.e2e;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.utn.socialnotifications.notifications.templates.dto.NotificationTemplateCreateRequest;
import com.utn.socialnotifications.notifications.templates.dto.NotificationTemplateUpdateRequest;
import com.utn.socialnotifications.notifications.templates.engine.NotificationTemplateEngine;
import com.utn.socialnotifications.notifications.templates.engine.RenderedNotification;
import com.utn.socialnotifications.notifications.templates.repository.NotificationTemplateJpaRepository;
import com.utn.socialnotifications.notifications.templates.repository.NotificationTemplateRepository;
import com.utn.socialnotifications.notifications.templates.service.NotificationTemplateAdminService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * G02-T12: covers G02-T02 BR-03 (a persisted version is immutable; editing creates a new version)
 * and G02-T10 BR-01 (after approving the new version, rendering uses it) on H2.
 */
@SpringBootTest
@SuppressWarnings("PMD.CommentSize")
class TemplateVersioningPersistenceTest {

    private static final String EVENT = "DESAFIO_RECORDATORIO_24H";
    private static final String ADMIN = "admin-ver";

    @Autowired
    private NotificationTemplateAdminService adminService;

    @Autowired
    private NotificationTemplateRepository repository;

    @Autowired
    private NotificationTemplateEngine engine;

    @Autowired
    private NotificationTemplateJpaRepository jpaRepository;

    @BeforeEach
    void cleanTable() {
        jpaRepository.deleteAll();
    }

    private static NotificationTemplateCreateRequest createRequest() {
        return new NotificationTemplateCreateRequest("TPL_VER", EVENT, "Título original",
                "Hola {{nombre_usuario}}", List.of("nombre_usuario"), Map.of(), Map.of());
    }

    private static NotificationTemplateUpdateRequest updateRequest(final String title, final String body) {
        return new NotificationTemplateUpdateRequest(EVENT, title, body, List.of("nombre_usuario"), Map.of(), Map.of());
    }

    @Test
    void editingAnApprovedTemplateKeepsThePreviousVersionContent() {
        adminService.create(createRequest(), ADMIN);
        adminService.approve("TPL_VER", ADMIN);

        adminService.update("TPL_VER", updateRequest("Título nuevo", "Nuevo {{nombre_usuario}}"), ADMIN);

        assertEquals("Título original", repository.findById("TPL_VER", 1).orElseThrow().getTitleTemplate());
        assertEquals("Título nuevo", repository.findById("TPL_VER", 2).orElseThrow().getTitleTemplate());
        assertEquals(2, repository.listVersions("TPL_VER").size());
    }

    @Test
    void renderingUsesTheNewlyApprovedVersionAfterAnEdit() {
        adminService.create(createRequest(), ADMIN);
        adminService.approve("TPL_VER", ADMIN);
        adminService.update("TPL_VER", updateRequest("Título nuevo", "Nuevo {{nombre_usuario}}"), ADMIN);
        adminService.approve("TPL_VER", ADMIN);

        RenderedNotification rendered = engine.render(EVENT, Map.of("nombre_usuario", "Ana"));

        assertEquals("Título nuevo", rendered.title());
        assertEquals("Nuevo Ana", rendered.body());
        assertEquals(2, rendered.version());
    }
}
