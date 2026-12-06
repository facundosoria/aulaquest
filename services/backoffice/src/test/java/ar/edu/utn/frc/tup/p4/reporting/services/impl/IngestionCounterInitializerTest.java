package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.entities.IngestionCounter;
import ar.edu.utn.frc.tup.p4.reporting.repositories.IngestionCounterRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@Tag("unit")
class IngestionCounterInitializerTest {

    private static final String TEAM = "T02";

    @Mock
    private IngestionCounterRepository ingestionCounterRepository;

    @InjectMocks
    private IngestionCounterInitializer initializer;

    @Test
    @DisplayName("ensureCounterExists saves and flushes empty counter for the source team")
    void ensureCounterExists_whenAbsent_savesAndFlushesEmptyCounter() {
        // WHEN
        initializer.ensureCounterExists(TEAM);

        // THEN
        ArgumentCaptor<IngestionCounter> captor = ArgumentCaptor.forClass(IngestionCounter.class);
        verify(ingestionCounterRepository).saveAndFlush(captor.capture());
        assertEquals(TEAM, captor.getValue().getSourceTeam());
        assertEquals(0, captor.getValue().getEventsProcessed());
    }

    @Test
    @DisplayName("ensureCounterExists catches DataIntegrityViolationException and does not propagate")
    void ensureCounterExists_whenDuplicateKey_catchesAndDoesNotThrow() {
        // GIVEN
        when(ingestionCounterRepository.saveAndFlush(any(IngestionCounter.class)))
                .thenThrow(new DataIntegrityViolationException("duplicate key value violates unique constraint"));

        // WHEN / THEN
        assertDoesNotThrow(() -> initializer.ensureCounterExists(TEAM));
        verify(ingestionCounterRepository).saveAndFlush(any(IngestionCounter.class));
    }
}
