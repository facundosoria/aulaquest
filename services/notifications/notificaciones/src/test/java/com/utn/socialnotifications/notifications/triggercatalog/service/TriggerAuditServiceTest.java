package com.utn.socialnotifications.notifications.triggercatalog.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerAudit;
import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerCatalog;
import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerChannel;
import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerStatus;
import com.utn.socialnotifications.notifications.triggercatalog.repository.TriggerAuditRepository;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class TriggerAuditServiceTest {

    private static final String ADMIN_ID = "admin-1";
    private static final String REASON = "Trigger approved by admin";

    @Mock
    private TriggerAuditRepository repository;

    private ObjectMapper objectMapper;

    private TriggerAuditService service;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE);
        service = new TriggerAuditService(repository, objectMapper);
    }

    private TriggerCatalog newTrigger(final String triggerId) {
        return new TriggerCatalog(
                UUID.randomUUID(),
                triggerId,
                "Nuevo desafio publicado",
                "TPL_APROBADA",
                TriggerStatus.ACTIVO,
                TriggerChannel.IN_APP,
                ADMIN_ID,
                Instant.parse("2026-09-01T10:00:00Z"),
                Instant.parse("2026-09-01T10:00:00Z")
        );
    }

    @Test
    void recordCreateStoresCreateActionWithNewSnapshotOnly() throws Exception {
        service.recordCreate(newTrigger("NUEVO_DESAFIO_PUBLICADO"), ADMIN_ID, REASON);

        ArgumentCaptor<TriggerAudit> captor =
                ArgumentCaptor.forClass(TriggerAudit.class);
        verify(repository).save(captor.capture());
        TriggerAudit audit = captor.getValue();

        assertEquals("CREATE", audit.getAction());
        assertEquals("NUEVO_DESAFIO_PUBLICADO", audit.getTriggerId());
        assertEquals(ADMIN_ID, audit.getAdminId());
        assertEquals(REASON, audit.getReason());
        assertNull(audit.getPreviousSnapshot(), "CREATE must not carry a previous snapshot");
        assertNotNull(audit.getNewSnapshot(), "CREATE must carry the new snapshot");
        assertNotNull(audit.getCreatedAt(), "audit rows must be timestamped");
        JsonNode snapshot = objectMapper.readTree(audit.getNewSnapshot());
        assertEquals("NUEVO_DESAFIO_PUBLICADO", snapshot.get("trigger_id").asText());
        assertEquals("Nuevo desafio publicado", snapshot.get("trigger_name").asText());
    }

    @Test
    void recordUpdateStoresUpdateActionWithBothSnapshots() throws Exception {
        service.recordUpdate(
                newTrigger("DESAFIO_ANTIGUO"),
                newTrigger("DESAFIO_ANTIGUO"),
                ADMIN_ID,
                REASON
        );

        ArgumentCaptor<TriggerAudit> captor =
                ArgumentCaptor.forClass(TriggerAudit.class);
        verify(repository).save(captor.capture());
        TriggerAudit audit = captor.getValue();

        assertEquals("UPDATE", audit.getAction());
        assertEquals("DESAFIO_ANTIGUO", audit.getTriggerId());
        assertEquals(ADMIN_ID, audit.getAdminId());
        assertEquals(REASON, audit.getReason());
        assertNotNull(audit.getPreviousSnapshot(), "UPDATE must carry the previous snapshot");
        assertNotNull(audit.getNewSnapshot(), "UPDATE must carry the new snapshot");
        assertTrue(audit.getPreviousSnapshot().contains("DESAFIO_ANTIGUO"),
                "previous snapshot must capture the prior state");
    }

    @Test
    void snapshotIsWellFormedJson() throws JsonProcessingException {
        service.recordCreate(newTrigger("NUEVO_DESAFIO_PUBLICADO"), ADMIN_ID, REASON);

        ArgumentCaptor<TriggerAudit> captor =
                ArgumentCaptor.forClass(TriggerAudit.class);
        verify(repository).save(captor.capture());
        JsonNode snapshot = objectMapper.readTree(captor.getValue().getNewSnapshot());
        assertEquals("ACTIVO", snapshot.get("status").asText());
        assertEquals("IN_APP", snapshot.get("channel").asText());
        assertEquals("TPL_APROBADA", snapshot.get("template_id").asText());
        assertEquals("admin-1", snapshot.get("updated_by_admin_id").asText());
    }

    @Test
    void recordCreateRejectsBlankReason() {
        assertThrows(IllegalArgumentException.class,
                () -> service.recordCreate(newTrigger("NUEVO_DESAFIO_PUBLICADO"), ADMIN_ID, "  "));
    }

    @Test
    void recordUpdateRejectsBlankReason() {
        assertThrows(IllegalArgumentException.class,
                () -> service.recordUpdate(newTrigger("A"), newTrigger("B"), ADMIN_ID, ""));
    }
}