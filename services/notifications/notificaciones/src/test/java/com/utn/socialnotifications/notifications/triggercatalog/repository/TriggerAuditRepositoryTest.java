package com.utn.socialnotifications.notifications.triggercatalog.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerAudit;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;

@DataJpaTest
class TriggerAuditRepositoryTest {

    @Autowired
    private TriggerAuditRepository repository;

    private TriggerAudit newAudit(final String action) {
        return new TriggerAudit(
                "NUEVO_DESAFIO_PUBLICADO",
                action,
                "admin-1",
                "Trigger approved",
                null,
                "{\"triggerId\":\"NUEVO_DESAFIO_PUBLICADO\"}",
                Instant.parse("2026-09-01T10:00:00Z")
        );
    }

    @Test
    void insertWorksAndLoadsByIdentifier() {
        TriggerAudit audit = repository.saveAndFlush(newAudit("CREATE"));

        TriggerAudit loaded = repository.findById(audit.getId()).orElseThrow();
        assertEquals("NUEVO_DESAFIO_PUBLICADO", loaded.getTriggerId());
        assertEquals("CREATE", loaded.getAction());
        assertEquals("admin-1", loaded.getAdminId());
        assertEquals("Trigger approved", loaded.getReason());
        assertEquals("{\"triggerId\":\"NUEVO_DESAFIO_PUBLICADO\"}", loaded.getNewSnapshot());
        assertNotNull(loaded.getCreatedAt());
    }

    @Test
    void insertAllowsNullPreviousSnapshot() {
        TriggerAudit audit = repository.saveAndFlush(newAudit("CREATE"));
        TriggerAudit loaded = repository.findById(audit.getId()).orElseThrow();
        assertTrue(loaded.getPreviousSnapshot() == null,
                "CREATE audit rows must allow a null previous snapshot");
    }

    @Test
    void deleteIsBlockedForAppendOnlyAudit() {
        TriggerAudit audit = repository.saveAndFlush(newAudit("CREATE"));
        assertThrows(UnsupportedOperationException.class, () -> repository.delete(audit));
        assertThrows(UnsupportedOperationException.class, () -> repository.deleteById(audit.getId()));
    }
}