package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.entities.IngestionCounter;
import ar.edu.utn.frc.tup.p4.reporting.repositories.IngestionCounterRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Initializes {@link IngestionCounter} records in an isolated transaction
 * to safely handle concurrent insertions without rolling back the
 * caller's transaction.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class IngestionCounterInitializer {

    /** Per-team running totals of the ingestion monitor. */
    private final IngestionCounterRepository ingestionCounterRepository;

    /**
     * Ensures an empty counter row exists for the source team.
     * Runs in {@link Propagation#REQUIRES_NEW} so that a duplicate key collision
     * rolls back only this transaction and is safely absorbed.
     *
     * @param sourceTeam team that publishes the events
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void ensureCounterExists(String sourceTeam) {
        try {
            ingestionCounterRepository.saveAndFlush(IngestionCounter.emptyFor(sourceTeam));
        } catch (DataIntegrityViolationException ex) {
            log.debug("Ingestion counter for source team {} was already initialized concurrently: {}",
                    sourceTeam, ex.getMessage());
        }
    }
}
