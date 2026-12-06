package ar.edu.utn.frc.tup.p4.reporting.repositories;

import ar.edu.utn.frc.tup.p4.reporting.entities.IngestedEvent;
import ar.edu.utn.frc.tup.p4.reporting.entities.ProjectionCheckpoint;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Append-only store of the events accepted from other teams (S7, HU08).
 */
@Repository
public interface IngestedEventRepository
        extends JpaRepository<IngestedEvent, UUID>, JpaSpecificationExecutor<IngestedEvent> {

    /**
     * Events matching a filter, in the order of the page (ingestion history).
     *
     * @param spec filter built by the service
     * @param pageable page and sort
     * @return the page of events
     */
    @Override
    Page<IngestedEvent> findAll(Specification<IngestedEvent> spec, Pageable pageable);

    // The event detail of an organization account: empty as well when the
    // event belongs to another organization.
    /**
     * One event of an organization.
     * @param id row of the event
     * @param organizationId organization of the caller
     * @return the event, empty when none matches
     */
    Optional<IngestedEvent> findByIdAndOrganizationId(UUID id, UUID organizationId);

    // Backed by uk_ingested_event_org_topic_event (V150).
    /**
     * Whether an event was already stored: the same event is one fact, not two.
     *
     * @param organizationId organization that owns the event
     * @param topic topic the event was read from
     * @param eventId identifier carried by the envelope
     * @return true when the history already holds the event
     */
    boolean existsByOrganizationIdAndTopicAndEventId(UUID organizationId, String topic, String eventId);

    // Backed by idx_ingested_event_team_type_received_at (V155). Teams and types
    // without events in the period are absent.
    /**
     * Accepted events per team and event type received in a period.
     *
     * @param from start of the period, inclusive
     * @param to end of the period, exclusive
     * @return one row per team and type with events in the period
     */
    @Query("""
            select e.sourceTeam as sourceTeam, e.eventType as eventType, count(e) as events
              from IngestedEvent e
             where e.receivedAt >= :from and e.receivedAt < :to
             group by e.sourceTeam, e.eventType
            """)
    List<SourceEventTypeCount> countBySourceTeamAndEventType(@Param("from") OffsetDateTime from,
            @Param("to") OffsetDateTime to);

    /**
     * Accepted events of one organization per team and event type in a period.
     *
     * @param from start of the period, inclusive
     * @param to end of the period, exclusive
     * @param organizationId organization that owns the events
     * @return one row per team and type with events of the organization in the period
     */
    @Query("""
            select e.sourceTeam as sourceTeam, e.eventType as eventType, count(e) as events
              from IngestedEvent e
             where e.organizationId = :organizationId and e.receivedAt >= :from and e.receivedAt < :to
             group by e.sourceTeam, e.eventType
            """)
    List<SourceEventTypeCount> countBySourceTeamAndEventTypeForOrganization(@Param("from") OffsetDateTime from,
            @Param("to") OffsetDateTime to, @Param("organizationId") UUID organizationId);

    // The four finders below sort by id after received_at: the events of one
    // Kafka batch share the instant, and without the id a page can repeat or
    // skip an event when the database breaks the tie differently each time.
    /**
     * Latest events of every source team, newest first.
     *
     * @param limit page holding the maximum number of events to return
     * @return the events, empty when none was ingested
     */
    List<IngestedEvent> findAllByOrderByReceivedAtDescIdDesc(Pageable limit);

    /**
     * Latest events of one source team, newest first.
     *
     * @param sourceTeam team that published the events
     * @param limit page holding the maximum number of events to return
     * @return the events, empty when the team never published
     */
    List<IngestedEvent> findBySourceTeamOrderByReceivedAtDescIdDesc(String sourceTeam, Pageable limit);

    // Backed by idx_ingested_event_org_received_at (V150).
    /**
     * Latest events of one organization, newest first.
     *
     * @param organizationId organization that owns the events
     * @param limit page holding the maximum number of events to return
     * @return the events, empty when the organization has none
     */
    List<IngestedEvent> findByOrganizationIdOrderByReceivedAtDescIdDesc(UUID organizationId, Pageable limit);

    /**
     * Latest events of one organization and source team, newest first.
     *
     * @param organizationId organization that owns the events
     * @param sourceTeam team that published the events
     * @param limit page holding the maximum number of events to return
     * @return the events, empty when none matches
     */
    List<IngestedEvent> findByOrganizationIdAndSourceTeamOrderByReceivedAtDescIdDesc(UUID organizationId,
            String sourceTeam, Pageable limit);

    // One grouped query for every team, backed by the received_at index
    // (idx_ingested_event_received_at). Teams without events in the window are absent.
    /**
     * Accepted events per source team received at or after an instant.
     *
     * @param since start of the window, inclusive
     * @return one row per team with events in the window, empty when none
     */
    @Query("""
            select e.sourceTeam as sourceTeam, count(e) as events
            from IngestedEvent e
            where e.receivedAt >= :since
            group by e.sourceTeam
            """)
    List<SourceEventCount> countBySourceTeamReceivedSince(@Param("since") OffsetDateTime since);

    // Backed by idx_ingested_event_org_received_at (V150). Teams without events
    // in the organization are absent.
    /**
     * Accepted events and the latest reception per source team of one organization.
     *
     * @param organizationId organization that owns the events
     * @return one row per team with events in the organization, empty when none
     */
    @Query("""
            select e.sourceTeam as sourceTeam, count(e) as events, max(e.receivedAt) as lastReceivedAt
              from IngestedEvent e
             where e.organizationId = :organizationId
             group by e.sourceTeam
            """)
    List<SourceEventTotals> summarizeBySourceTeamForOrganization(@Param("organizationId") UUID organizationId);

    // Backed by idx_ingested_event_org_received_at (V150). Teams without events
    // in the window are absent.
    /**
     * Accepted events per source team of an organization since an instant.
     *
     * @param organizationId organization that owns the events
     * @param since start of the window, inclusive
     * @return one row per team with events in the window, empty when none
     */
    @Query("""
            select e.sourceTeam as sourceTeam, count(e) as events
              from IngestedEvent e
             where e.organizationId = :organizationId and e.receivedAt >= :since
             group by e.sourceTeam
            """)
    List<SourceEventCount> countBySourceTeamReceivedSinceForOrganization(
            @Param("organizationId") UUID organizationId, @Param("since") OffsetDateTime since);

    // Keyset over (receivedAt, id) instead of an offset: the projector resumes
    // right after its checkpoint, and the upper bound leaves out the events
    // whose consumer transaction may still be committing. The receivedAt >=
    // bound is redundant with the OR, but it is what lets PostgreSQL start the
    // index scan at the checkpoint instead of filtering every older event.
    // Events of the given team and types received after a checkpoint, oldest
    // first. The source team is part of the filter because a topic can carry
    // the same event type from two teams: practice-service (T05) publishes on
    // challenges.events next to the engine (T03).
    /**
     * @param sourceTeam team the projection reads, e.g. T03
     * @param eventTypes event types to project
     * @param after checkpoint: last projected receivedAt and row id
     * @param receivedUntil latest receivedAt to include
     * @param limit page holding the maximum number of events to return
     * @return the events, empty when nothing new arrived
     */
    @Query("""
            select e from IngestedEvent e
            where e.sourceTeam = :sourceTeam
              and e.eventType in :eventTypes
              and e.receivedAt >= :#{#after.lastReceivedAt}
              and (e.receivedAt > :#{#after.lastReceivedAt}
                   or (e.receivedAt = :#{#after.lastReceivedAt} and e.id > :#{#after.lastEventRowId}))
              and e.receivedAt <= :receivedUntil
            order by e.receivedAt asc, e.id asc
            """)
    List<IngestedEvent> findProjectableAfter(@Param("sourceTeam") String sourceTeam,
            @Param("eventTypes") Collection<String> eventTypes,
            @Param("after") ProjectionCheckpoint after,
            @Param("receivedUntil") OffsetDateTime receivedUntil,
            Pageable limit);
}
