package ar.edu.utn.frc.tup.p4.reporting.repositories;

import ar.edu.utn.frc.tup.p4.reporting.entities.IngestionCounter;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * Running ingestion totals, one row per source team (S7, HU08/HU10).
 *
 * <p>The increments run as a single UPDATE in the database, so two events of
 * the same team handled at once cannot overwrite each other's count.</p>
 */
@Repository
public interface IngestionCounterRepository extends JpaRepository<IngestionCounter, String> {

    /**
     * Every source team counter in a stable order for the freshness report.
     *
     * @return the counters, empty when no team was recorded yet
     */
    List<IngestionCounter> findAllByOrderBySourceTeamAsc();

    /**
     * Counts one accepted event and moves the last event instant.
     *
     * @param sourceTeam team that published the event
     * @param receivedAt instant the event was accepted
     * @return rows updated, 0 when the team has no counter yet
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE IngestionCounter c SET c.eventsProcessed = c.eventsProcessed + 1, "
            + "c.lastEventAt = :receivedAt WHERE c.sourceTeam = :sourceTeam")
    int incrementProcessed(@Param("sourceTeam") String sourceTeam,
                           @Param("receivedAt") OffsetDateTime receivedAt);

    /**
     * Counts one redelivery discarded by the deduplication.
     *
     * @param sourceTeam team that published the event
     * @return rows updated, 0 when the team has no counter yet
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE IngestionCounter c SET c.duplicatesDiscarded = c.duplicatesDiscarded + 1 "
            + "WHERE c.sourceTeam = :sourceTeam")
    int incrementDuplicates(@Param("sourceTeam") String sourceTeam);

    /**
     * Counts one malformed event sent to the Dead Letter Topic.
     *
     * @param sourceTeam team that published the event
     * @return rows updated, 0 when the team has no counter yet
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE IngestionCounter c SET c.deadLettered = c.deadLettered + 1 "
            + "WHERE c.sourceTeam = :sourceTeam")
    int incrementDeadLettered(@Param("sourceTeam") String sourceTeam);
}
