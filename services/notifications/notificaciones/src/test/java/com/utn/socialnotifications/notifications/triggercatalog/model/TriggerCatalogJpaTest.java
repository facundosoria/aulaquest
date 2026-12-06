package com.utn.socialnotifications.notifications.triggercatalog.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;

@DataJpaTest
class TriggerCatalogJpaTest {

    @PersistenceContext
    private EntityManager entityManager;

    private TriggerCatalog newTrigger(final UUID id, final String triggerId) {
        return new TriggerCatalog(
                id,
                triggerId,
                "Nuevo desafio publicado",
                "TPL_APROBADA",
                TriggerStatus.ACTIVO,
                TriggerChannel.IN_APP,
                "admin-1",
                Instant.parse("2026-09-01T10:00:00Z"),
                Instant.parse("2026-09-01T10:00:00Z")
        );
    }

    @Test
    void savesAndLoadsTriggerCatalogRoundTrip() {
        UUID id = UUID.randomUUID();
        entityManager.persist(newTrigger(id, "NUEVO_DESAFIO_PUBLICADO"));
        entityManager.flush();
        entityManager.clear();

        TriggerCatalog loaded = entityManager.find(TriggerCatalog.class, id);
        assertNotNull(loaded);
        assertEquals("NUEVO_DESAFIO_PUBLICADO", loaded.getTriggerId());
        assertEquals("Nuevo desafio publicado", loaded.getTriggerName());
        assertEquals("TPL_APROBADA", loaded.getTemplateId());
        assertEquals(TriggerStatus.ACTIVO, loaded.getStatus());
        assertEquals(TriggerChannel.IN_APP, loaded.getChannel());
        assertEquals("admin-1", loaded.getUpdatedByAdminId());
        assertEquals(Instant.parse("2026-09-01T10:00:00Z"), loaded.getCreatedAt());
        assertEquals(Instant.parse("2026-09-01T10:00:00Z"), loaded.getUpdatedAt());
    }

    @Test
    void mapsInactiveStatusRoundTrip() {
        UUID id = UUID.randomUUID();
        TriggerCatalog inactive = new TriggerCatalog(
                id,
                "DESAFIO_ENPAUSADO",
                "Desafio en pausa",
                "TPL_APROBADA",
                TriggerStatus.INACTIVO,
                TriggerChannel.IN_APP,
                "admin-1",
                Instant.parse("2026-09-01T10:00:00Z"),
                Instant.parse("2026-09-01T10:00:00Z")
        );
        entityManager.persist(inactive);
        entityManager.flush();
        entityManager.clear();

        TriggerCatalog loaded = entityManager.find(TriggerCatalog.class, id);
        assertNotNull(loaded);
        assertEquals(TriggerStatus.INACTIVO, loaded.getStatus());
    }

    @Test
    void persistsTheSystemRequiredFlagRoundTrip() {
        UUID mandatoryId = UUID.randomUUID();
        entityManager.persist(new TriggerCatalog(
                mandatoryId, "VENCIMIENTO_CONSERVACION", "Vencimiento de conservacion", "TPL_APROBADA",
                TriggerStatus.ACTIVO, TriggerChannel.IN_APP, "admin-1",
                Instant.parse("2026-09-01T10:00:00Z"), Instant.parse("2026-09-01T10:00:00Z"), true));
        UUID normalId = UUID.randomUUID();
        entityManager.persist(newTrigger(normalId, "CURSO_NUEVO"));
        entityManager.flush();
        entityManager.clear();

        assertTrue(entityManager.find(TriggerCatalog.class, mandatoryId).isSystemRequired());
        assertFalse(entityManager.find(TriggerCatalog.class, normalId).isSystemRequired());
    }

    @Test
    void duplicateTriggerIdRaisesConstraintViolation() {
        UUID firstId = UUID.randomUUID();
        UUID secondId = UUID.randomUUID();
        entityManager.persist(newTrigger(firstId, "NUEVO_DESAFIO_PUBLICADO"));
        entityManager.flush();
        entityManager.clear();

        entityManager.persist(newTrigger(secondId, "NUEVO_DESAFIO_PUBLICADO"));
        // Spring 7 no longer translates raw EntityManager exceptions to DataIntegrityViolationException;
        // the translated type (DataIntegrityViolationException) is asserted at the repository boundary
        // in TriggerCatalogRepositoryTest. Here the unique constraint is enforced at the JPA boundary.
        assertThrows(ConstraintViolationException.class, entityManager::flush);
    }
}