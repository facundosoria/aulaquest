package ar.edu.utn.frc.tup.p4.reporting.repositories;

import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionFailureStatus;
import ar.edu.utn.frc.tup.p4.reporting.entities.IngestionFailure;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Records the reporting consumers could not ingest (ingestion monitor, V155).
 */
@Repository
@SuppressWarnings("PMD.CommentSize")
public interface IngestionFailureRepository
        extends JpaRepository<IngestionFailure, UUID>, JpaSpecificationExecutor<IngestionFailure> {

    /**
     * Failures matching a filter, in the order of the page.
     *
     * @param spec filter built by the service
     * @param pageable page and sort
     * @return the page of failures
     */
    @Override
    Page<IngestionFailure> findAll(Specification<IngestionFailure> spec, Pageable pageable);

    // A fixed event recovers every open failure of its id: the producer may
    // have sent the broken one more than once. Open means no recovered_at:
    // V155 keeps it null exactly while the status is FAILED. The same eventId
    // of another organization is another event: only the failures of the
    // event's organization are recovered, plus those without one (rejected
    // before their organization was trusted), which no organization sees.
    /**
     * Marks the open failures of an event as recovered.
     * @param sourceTeam team that published the event
     * @param eventId eventId of the event just processed
     * @param organizationId organization of the event just processed
     * @param recoveredAt instant the event was processed
     * @param recovered status to set, RECOVERED
     * @return failures recovered, 0 when the event never failed
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update IngestionFailure f
               set f.status = :recovered, f.recoveredAt = :recoveredAt
             where f.sourceTeam = :sourceTeam
               and f.eventId = :eventId
               and (f.organizationId = :organizationId or f.organizationId is null)
               and f.recoveredAt is null
            """)
    int markRecovered(@Param("sourceTeam") String sourceTeam, @Param("eventId") String eventId,
            @Param("organizationId") UUID organizationId,
            @Param("recoveredAt") OffsetDateTime recoveredAt,
            @Param("recovered") IngestionFailureStatus recovered);

    // The trace an organization account sees in the event detail.
    /**
     * Failures of an event in its organization, newest first.
     * @param sourceTeam team that published the event
     * @param eventId eventId of the event
     * @param organizationId organization of the event
     * @return the failures, empty when the event never failed
     */
    List<IngestionFailure> findBySourceTeamAndEventIdAndOrganizationIdOrderByFailedAtDesc(String sourceTeam,
            String eventId, UUID organizationId);

    // The trace the platform sees in the event detail: also the failures
    // without organization.
    /**
     * Failures of an event in its organization or without one, newest first.
     * @param sourceTeam team that published the event
     * @param eventId eventId of the event
     * @param organizationId organization of the event
     * @return the failures, empty when the event never failed
     */
    @Query("""
            select f from IngestionFailure f
             where f.sourceTeam = :sourceTeam
               and f.eventId = :eventId
               and (f.organizationId = :organizationId or f.organizationId is null)
             order by f.failedAt desc
            """)
    List<IngestionFailure> findPlatformTrace(@Param("sourceTeam") String sourceTeam,
            @Param("eventId") String eventId, @Param("organizationId") UUID organizationId);

    // One grouped query for every team over the period, backed by
    // idx_ingestion_failure_failed_at. Teams without failures are absent.
    /**
     * Failures per team recorded in a period, split by their current status.
     *
     * @param from start of the period, inclusive
     * @param to end of the period, exclusive
     * @return one row per team and status with failures in the period
     */
    @Query("""
            select f.sourceTeam as sourceTeam, f.status as status, count(f) as failures,
                   max(f.failedAt) as lastFailedAt
              from IngestionFailure f
             where f.failedAt >= :from and f.failedAt < :to
             group by f.sourceTeam, f.status
            """)
    List<SourceFailureCount> countBySourceTeamAndStatus(@Param("from") OffsetDateTime from,
            @Param("to") OffsetDateTime to);

    /**
     * Failures of one organization per team recorded in a period, split by status.
     *
     * @param from start of the period, inclusive
     * @param to end of the period, exclusive
     * @param organizationId organization that owns the failures
     * @return one row per team and status with failures of the organization in the period
     */
    @Query("""
            select f.sourceTeam as sourceTeam, f.status as status, count(f) as failures,
                   max(f.failedAt) as lastFailedAt
              from IngestionFailure f
             where f.organizationId = :orgId and f.failedAt >= :from and f.failedAt < :to
             group by f.sourceTeam, f.status
            """)
    List<SourceFailureCount> countBySourceTeamAndStatusForOrganization(@Param("from") OffsetDateTime from,
            @Param("to") OffsetDateTime to, @Param("orgId") UUID organizationId);

    /**
     * Failures per team that went to the DLT, over the whole history.
     * Compared with ingestion_counter.dead_lettered it tells how many DLT
     * records predate V155 and so have no detail.
     *
     * @return one row per team with detailed DLT failures
     */
    @Query("""
            select f.sourceTeam as sourceTeam, count(f) as failures
              from IngestionFailure f
             where f.deadLettered = true
             group by f.sourceTeam
            """)
    List<SourceDeadLetterCount> countDeadLetteredBySourceTeam();

    // Failures without an organization belong to no organization, so they never match.
    /**
     * Failures per team that went to the DLT in one organization, over its whole history.
     *
     * @param organizationId organization that owns the failures
     * @return one row per team with DLT failures in the organization
     */
    @Query("""
            select f.sourceTeam as sourceTeam, count(f) as failures
              from IngestionFailure f
             where f.deadLettered = true and f.organizationId = :organizationId
             group by f.sourceTeam
            """)
    List<SourceDeadLetterCount> countDeadLetteredBySourceTeamForOrganization(
            @Param("organizationId") UUID organizationId);
}
