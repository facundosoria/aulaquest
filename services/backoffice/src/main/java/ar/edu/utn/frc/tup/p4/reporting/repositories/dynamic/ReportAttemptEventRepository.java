package ar.edu.utn.frc.tup.p4.reporting.repositories.dynamic;

import ar.edu.utn.frc.tup.p4.reporting.entities.IngestedEvent;
import jakarta.persistence.QueryHint;
import org.hibernate.jpa.HibernateHints;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Read side of the dynamic report engine (US-15) over the ingested events.
 * Its only query is constant text: every value travels as a bind parameter
 * and none of them comes from the request.
 */
@SuppressWarnings("PMD.CommentSize") // Checkstyle requires one @param per argument
public interface ReportAttemptEventRepository extends Repository<IngestedEvent, UUID> {

    /**
     * Streams the events that close an attempt inside [start, end).
     * @param organizationId organization read; null reads every organization
     * @param sourceTeams teams that publish the events
     * @param eventTypes event types that close an attempt
     * @param periodStart first instant of the period, inclusive
     * @param periodEnd first instant after the period, exclusive
     * @return the events; the caller closes the stream in its transaction
     */
    @Query("""
            select e.eventId as eventId, e.occurredAt as occurredAt, e.eventType as eventType, e.payload as payload
            from IngestedEvent e
            where (:organizationId is null or e.organizationId = :organizationId)
              and e.sourceTeam in :sourceTeams and e.eventType in :eventTypes
              and e.occurredAt >= :periodStart and e.occurredAt < :periodEnd
            """)
    // Without a fetch size the PostgreSQL driver loads the whole result in
    // memory before the stream gives its first row: 500 rows per round trip.
    @QueryHints(@QueryHint(name = HibernateHints.HINT_FETCH_SIZE, value = "500"))
    Stream<AttemptEventRow> streamAttempts(@Param("organizationId") UUID organizationId,
            @Param("sourceTeams") Collection<String> sourceTeams,
            @Param("eventTypes") Collection<String> eventTypes,
            @Param("periodStart") OffsetDateTime periodStart,
            @Param("periodEnd") OffsetDateTime periodEnd);
}
