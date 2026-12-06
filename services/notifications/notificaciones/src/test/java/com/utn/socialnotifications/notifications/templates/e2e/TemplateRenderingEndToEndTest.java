package com.utn.socialnotifications.notifications.templates.e2e;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.notifications.templates.dto.NotificationTemplateCreateRequest;
import com.utn.socialnotifications.notifications.templates.engine.NotificationTemplateEngine;
import com.utn.socialnotifications.notifications.templates.engine.RenderedNotification;
import com.utn.socialnotifications.notifications.templates.repository.NotificationTemplateJpaRepository;
import com.utn.socialnotifications.notifications.templates.service.NotificationTemplateAdminService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * G02-T12 end-to-end flow: register a template through the admin API (T07), approve it, then
 * render through the cache-aware resolver (T04 + T05 + T10). Runs on H2 so it always executes in CI.
 */
@SpringBootTest
@SuppressWarnings("PMD.CommentSize")
class TemplateRenderingEndToEndTest {

    private static final String EVENT = "DESAFIO_RECORDATORIO_24H";
    private static final String ADMIN = "admin-e2e";

    @Autowired
    private NotificationTemplateAdminService adminService;

    @Autowired
    private NotificationTemplateEngine engine;

    @Autowired
    private NotificationTemplateJpaRepository jpaRepository;

    @BeforeEach
    void cleanTable() {
        jpaRepository.deleteAll();
    }

    private static NotificationTemplateCreateRequest request(final String templateId, final String body) {
        return new NotificationTemplateCreateRequest(templateId, EVENT, "Tu desafío vence pronto", body,
                List.of("nombre_usuario"), Map.of("titulo_curso", "tu curso"), Map.of());
    }

    private void registerAndApprove(final String templateId, final String body) {
        adminService.create(request(templateId, body), ADMIN);
        adminService.approve(templateId, ADMIN);
    }

    @Test
    void rendersAnApprovedTemplateEndToEnd() {
        registerAndApprove("TPL_E2E", "Hola {{nombre_usuario}}, tu desafío en {{titulo_curso}} vence pronto");

        RenderedNotification rendered = engine.render(EVENT, Map.of("nombre_usuario", "Ana"));

        assertTrue(rendered.templateFound());
        assertEquals("Hola Ana, tu desafío en tu curso vence pronto", rendered.body());
        assertEquals("Tu desafío vence pronto", rendered.title());
    }

    @Test
    void sanitizesInjectedValuesBeforeRendering() {
        registerAndApprove("TPL_E2E_XSS", "Hola {{nombre_usuario}}");

        RenderedNotification rendered = engine.render(EVENT,
                Map.of("nombre_usuario", "<script>alert('xss')</script>Ana"));

        assertTrue(rendered.templateFound());
        assertFalse(rendered.body().contains("<script>"), rendered.body());
        assertTrue(rendered.body().contains("Ana"));
    }

    @Test
    void fallsBackWhenThePayloadOmitsAnOptionalVariable() {
        registerAndApprove("TPL_E2E_FALLBACK", "Hola {{nombre_usuario}}, curso {{titulo_curso}}");

        RenderedNotification rendered = engine.render(EVENT, Map.of("nombre_usuario", "Ana"));

        assertEquals("Hola Ana, curso tu curso", rendered.body());
    }

    @Test
    void reportsNotFoundWithoutThrowingWhenThereIsNoApprovedTemplate() {
        RenderedNotification rendered = engine.render("EVENTO_SIN_PLANTILLA", Map.of());

        assertFalse(rendered.templateFound());
    }
}
