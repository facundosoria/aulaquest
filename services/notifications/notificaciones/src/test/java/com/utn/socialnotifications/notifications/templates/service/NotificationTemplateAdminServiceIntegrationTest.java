package com.utn.socialnotifications.notifications.templates.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.notifications.templates.dto.NotificationTemplateCreateRequest;
import com.utn.socialnotifications.notifications.templates.dto.NotificationTemplateResponse;
import com.utn.socialnotifications.notifications.templates.dto.NotificationTemplateUpdateRequest;
import com.utn.socialnotifications.notifications.templates.model.TemplateStatus;
import com.utn.socialnotifications.notifications.templates.repository.NotificationTemplateJpaRepository;
import com.utn.socialnotifications.notifications.templates.repository.NotificationTemplateRepository;
import com.utn.socialnotifications.support.PostgresIntegrationTest;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * G02-T07 acceptance against a real PostgreSQL: the whole admin lifecycle keeps the
 * version history and leaves at most one approved version per event type.
 */
class NotificationTemplateAdminServiceIntegrationTest extends PostgresIntegrationTest {

    private static final String EVENT = "DESAFIO_RECORDATORIO_24H";
    private static final String ADMIN = "admin-integration";

    @Autowired
    private NotificationTemplateAdminService service;

    @Autowired
    private NotificationTemplateRepository repository;

    @Autowired
    private NotificationTemplateJpaRepository jpaRepository;

    @BeforeEach
    void cleanTable() {
        jpaRepository.deleteAll();
    }

    private static NotificationTemplateCreateRequest createRequest() {
        return new NotificationTemplateCreateRequest("TPL_IT", EVENT, "Tu desafío vence pronto",
                "Hola {{nombre_usuario}}", List.of("nombre_usuario"), Map.of(), Map.of());
    }

    private static NotificationTemplateUpdateRequest updateRequest() {
        return new NotificationTemplateUpdateRequest(EVENT, "Título nuevo", "Nuevo {{nombre_usuario}}",
                List.of("nombre_usuario"), Map.of(), Map.of());
    }

    @Test
    void fullLifecycleKeepsHistoryAndASingleApprovedVersion() {
        NotificationTemplateResponse created = service.create(createRequest(), ADMIN);
        assertEquals(TemplateStatus.BORRADOR, created.status());
        assertEquals(1, created.version());

        NotificationTemplateResponse approved = service.approve("TPL_IT", ADMIN);
        assertEquals(TemplateStatus.APROBADA, approved.status());
        assertEquals(1, approved.version());

        NotificationTemplateResponse edited = service.update("TPL_IT", updateRequest(), ADMIN);
        assertEquals(TemplateStatus.BORRADOR, edited.status());
        assertEquals(2, edited.version());

        NotificationTemplateResponse secondApproval = service.approve("TPL_IT", ADMIN);
        assertEquals(TemplateStatus.APROBADA, secondApproval.status());
        assertEquals(2, secondApproval.version());

        assertEquals(2, service.get("TPL_IT").versions().size());
        assertEquals(TemplateStatus.DEPRECADA, repository.findById("TPL_IT", 1).orElseThrow().getStatus());
        assertTrue(repository.findApprovedByEventType(EVENT).isPresent());
        assertEquals(2, repository.findApprovedByEventType(EVENT).orElseThrow().getVersion());

        NotificationTemplateResponse deprecated = service.deprecate("TPL_IT", ADMIN);
        assertEquals(TemplateStatus.DEPRECADA, deprecated.status());
        assertTrue(repository.findApprovedByEventType(EVENT).isEmpty());
    }
}
