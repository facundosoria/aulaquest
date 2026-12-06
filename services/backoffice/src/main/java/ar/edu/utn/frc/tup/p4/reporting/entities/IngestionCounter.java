package ar.edu.utn.frc.tup.p4.reporting.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;

/**
 * Running ingestion totals of one source team (S7, HU08/HU10). Freshness is
 * not stored: it is computed at read time from {@link #lastEventAt} and PAR-23.
 */
@Entity
@Table(name = "ingestion_counter", schema = "reporting")
@Getter
@Setter
@NoArgsConstructor
public class IngestionCounter {

    /** Column length of the source team code. */
    private static final int SOURCE_TEAM_LENGTH = 50;

    /** Team that publishes the events, e.g. T02 or T03. */
    @Id
    @Column(name = "source_team", nullable = false, updatable = false, length = SOURCE_TEAM_LENGTH)
    private String sourceTeam;

    /** Events accepted and recorded in {@code ingested_event}. */
    @Column(name = "events_processed", nullable = false)
    private long eventsProcessed;

    /** Redeliveries discarded by the eventId deduplication. */
    @Column(name = "duplicates_discarded", nullable = false)
    private long duplicatesDiscarded;

    /** Malformed events sent to the Dead Letter Topic. */
    @Column(name = "dead_lettered", nullable = false)
    private long deadLettered;

    /** Instant of the last accepted event; null while the team never published. */
    @Column(name = "last_event_at")
    private OffsetDateTime lastEventAt;

    /**
     * Creates the empty counter of a source team.
     *
     * @param team team that publishes the events
     * @return a counter at zero with no last event
     */
    public static IngestionCounter emptyFor(String team) {
        IngestionCounter counter = new IngestionCounter();
        counter.setSourceTeam(team);
        return counter;
    }
}
