package com.utn.socialnotifications.notifications.triggercatalog.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerCatalog;
import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerChannel;
import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerStatus;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;

@DataJpaTest
class TriggerCatalogRepositoryTest {

    @Autowired
    private TriggerCatalogRepository repository;

    private TriggerCatalog newTrigger(final UUID id, final String triggerId, final String triggerName) {
        return new TriggerCatalog(
                id,
                triggerId,
                triggerName,
                "TPL_APROBADA",
                TriggerStatus.ACTIVO,
                TriggerChannel.IN_APP,
                "admin-1",
                Instant.parse("2026-09-01T10:00:00Z"),
                Instant.parse("2026-09-01T10:00:00Z")
        );
    }

    @Test
    void savesAndFindsByTriggerId() {
        UUID id = UUID.randomUUID();
        repository.saveAndFlush(newTrigger(id, "NUEVO_DESAFIO_PUBLICADO", "Nuevo desafio publicado"));

        Optional<TriggerCatalog> loaded = repository.findByTriggerId("NUEVO_DESAFIO_PUBLICADO");
        assertTrue(loaded.isPresent());
        assertEquals(id, loaded.get().getId());
        assertEquals("Nuevo desafio publicado", loaded.get().getTriggerName());
        assertEquals("TPL_APROBADA", loaded.get().getTemplateId());
        assertEquals(TriggerStatus.ACTIVO, loaded.get().getStatus());
        assertEquals(TriggerChannel.IN_APP, loaded.get().getChannel());
    }

    @Test
    void existsByTriggerIdMatchesSavedRows() {
        repository.saveAndFlush(newTrigger(UUID.randomUUID(), "DESAFIO_SEMANAL", "Desafio semanal"));
        assertTrue(repository.existsByTriggerId("DESAFIO_SEMANAL"));
        assertFalse(repository.existsByTriggerId("DESAFIO_DESCONOCIDO"));
    }

    @Test
    void duplicateTriggerIdRaisesDataIntegrityViolation() {
        repository.saveAndFlush(newTrigger(UUID.randomUUID(), "NUEVO_DESAFIO_PUBLICADO", "Primero"));

        assertThrows(
                DataIntegrityViolationException.class,
                () -> repository.saveAndFlush(
                        newTrigger(UUID.randomUUID(), "NUEVO_DESAFIO_PUBLICADO", "Duplicado"))
        );
    }

    @Test
    void findAllReturnsStableOrderByTriggerId() {
        repository.saveAndFlush(newTrigger(UUID.randomUUID(), "ZZZ_DESAFIO", "Zeta"));
        repository.saveAndFlush(newTrigger(UUID.randomUUID(), "AAA_DESAFIO", "Alpha"));
        repository.saveAndFlush(newTrigger(UUID.randomUUID(), "MMM_DESAFIO", "Mu"));

        List<TriggerCatalog> all = repository.findAllByOrderByTriggerIdAsc();
        assertEquals(List.of("AAA_DESAFIO", "MMM_DESAFIO", "ZZZ_DESAFIO"),
                all.stream().map(TriggerCatalog::getTriggerId).toList());
    }

    @Test
    void deleteSurfaceIsBlockedForAppendOnlyCatalog() {
        UUID id = UUID.randomUUID();
        TriggerCatalog saved = repository.saveAndFlush(
                newTrigger(id, "NUEVO_DESAFIO_PUBLICADO", "Nuevo desafio publicado"));

        assertThrows(UnsupportedOperationException.class, () -> repository.delete(saved));
        assertThrows(UnsupportedOperationException.class, () -> repository.deleteById(id));
        assertThrows(UnsupportedOperationException.class, () -> repository.deleteAll());
    }
}