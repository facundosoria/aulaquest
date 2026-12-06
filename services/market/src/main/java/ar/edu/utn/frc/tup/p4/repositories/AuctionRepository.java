package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Persistence access to auctions without clock or transition side effects. */
public interface AuctionRepository extends JpaRepository<AuctionEntity, UUID>,
        JpaSpecificationExecutor<AuctionEntity> {

    /** Named parameter of the course in the listing queries. */
    String COURSE_ID = "courseId";
    /** Named parameter of the reference instant in the time-bound queries. */
    String NOW = "now";
    /** Named parameter of the inclusive closing-moment boundary in the closing queries. */
    String BOUND = "bound";
    /** Named parameter of the states in the listing queries. */
    String STATUSES = "statuses";
    /** Named parameter of the organization in the listing queries. */
    String ORGANIZATION_ID = "organizationId";
    /** Named parameter of the last visited identifier in the keyset queries. */
    String LAST_ID = "afterId";

    /**
     * Lists currently open auctions by nearest closing time and stable
     *     identity.
     * @param organizationId organization the auctions must belong to
     * @param courseId local cohort identifier
     * @param now inclusive opening and exclusive closing boundary
     * @return auctions in closing-time order
     */
    @Query("""
            select a from AuctionEntity a
            where a.organizationId = :organizationId and a.courseId = :courseId
              and a.status = ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus.OPEN
              and a.startsAt <= :now and a.endsAt > :now
            order by a.endsAt asc, a.id asc
            """)
    List<AuctionEntity> findOpenByCourseId(@Param(ORGANIZATION_ID) UUID organizationId,
                                           @Param(COURSE_ID) String courseId,
                                           @Param(NOW) LocalDateTime now);

    /**
     * Finds an auction within its organization for background writes.
     * @param organizationId organization of the auction
     * @param id auction identifier
     * @return matching auction, or empty
     */
    Optional<AuctionEntity> findByOrganizationIdAndId(UUID organizationId, UUID id);

    /**
     * Finds an auction only inside its own organization and course, so the
     * auction of another organization or course is not found.
     * @param organizationId organization the auction must belong to
     * @param id auction identifier
     * @param courseId local cohort identifier
     * @return the auction, or empty when it does not exist in the course
     */
    Optional<AuctionEntity> findByOrganizationIdAndIdAndCourseId(UUID organizationId, UUID id, String courseId);

    /**
     * Lists the identifiers of the auctions in a state, for the sweeps that
     * look for settlements that are complete.
     * @param status state to select
     * @param limit maximum number of auctions
     * @return identifiers, ordered
     */
    @Query("select a.id from AuctionEntity a where a.status = :status order by a.id asc")
    List<UUID> findIdsByStatus(@Param("status") AuctionStatus status, Limit limit);

    /**
     * Lists the identifiers of the auctions in a state that follow a given
     * one, the keyset continuation of {@link #findIdsByStatus}.
     * @param status state to select
     * @param afterId last identifier already visited
     * @param limit maximum number of auctions
     * @return identifiers after {@code afterId}, ordered
     */
    @Query("select a.id from AuctionEntity a where a.status = :status and a.id > :afterId order by a.id asc")
    List<UUID> findIdsByStatusAfter(@Param("status") AuctionStatus status, @Param(LAST_ID) UUID afterId,
            Limit limit);

    /**
     * Finds and locks one auction by its identifier, so a closing of the
     * auction reads the confirmed bids under the same row lock a withdrawal
     * takes: a bid that withdrew meanwhile can no longer be counted and leave
     * the auction waiting for a winner that does not exist (US-8395,
     * Task-8413). Used by the global closing sweep, which carries the globally
     * unique auction id and the version it read.
     * @param id auction identifier
     * @return the locked auction, or empty when it does not exist
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from AuctionEntity a where a.id = :id")
    Optional<AuctionEntity> findByIdForUpdate(@Param("id") UUID id);

    /**
     * Finds and locks one auction of an organization, for the administrator's
     * actions on a failed settlement: an auction of another organization is
     * never locked nor found.
     * @param organizationId organization the auction must belong to
     * @param id auction identifier
     * @return the locked auction, or empty when it does not exist in the organization
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from AuctionEntity a where a.organizationId = :organizationId and a.id = :id")
    Optional<AuctionEntity> findByOrganizationIdAndIdForUpdate(@Param(ORGANIZATION_ID) UUID organizationId,
            @Param("id") UUID id);

    /**
     * Finds and locks one auction of an organization and course, so a
     * withdrawal serializes on the auction row with the closing, the
     * cancellation and the archiving of the same auction (US-8395, Task-8413).
     * @param organizationId organization the auction must belong to
     * @param id auction identifier
     * @param courseId local cohort identifier
     * @return the locked auction, or empty when it does not exist in the
     *     organization and course
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select a from AuctionEntity a
            where a.organizationId = :organizationId and a.id = :id and a.courseId = :courseId
            """)
    Optional<AuctionEntity> findByOrganizationIdAndIdAndCourseIdForUpdate(
            @Param(ORGANIZATION_ID) UUID organizationId, @Param("id") UUID id,
            @Param(COURSE_ID) String courseId);

    /**
     * Locks the auctions of a course and organization in one state, oldest
     * first, so an archived cohort cancels each one while a concurrent
     * professor cancellation waits and then fails its version check (US-8398
     * CA4).
     * @param organizationId organization the auctions must belong to
     * @param courseId local cohort identifier
     * @param status state to select
     * @return the locked auctions ordered by creation and identity
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select a from AuctionEntity a
            where a.organizationId = :organizationId and a.courseId = :courseId and a.status = :status
            order by a.createdAt asc, a.id asc
            """)
    List<AuctionEntity> findByOrganizationIdAndCourseIdAndStatusForUpdate(
            @Param(ORGANIZATION_ID) UUID organizationId, @Param(COURSE_ID) String courseId,
            @Param("status") AuctionStatus status);

    /**
     * Locks the auctions of a course and organization in any of the given
     * states, oldest first, in one query so the archive takes its locks in a
     * single stable order (issue #357).
     * @param organizationId organization the auctions must belong to
     * @param courseId local cohort identifier
     * @param statuses states to select
     * @return the locked auctions ordered by creation and identity
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select a from AuctionEntity a
            where a.organizationId = :organizationId and a.courseId = :courseId and a.status in :statuses
            order by a.createdAt asc, a.id asc
            """)
    List<AuctionEntity> findByOrganizationIdAndCourseIdAndStatusInForUpdate(
            @Param(ORGANIZATION_ID) UUID organizationId, @Param(COURSE_ID) String courseId,
            @Param("statuses") Collection<AuctionStatus> statuses);

    /**
     * Lists the organizations that own auctions of a course in any state, so a
     * cohort archive can check its organization against the course rows. Every
     * state counts, so a repeated archive still finds the organization after
     * its open auctions were cancelled.
     * @param courseId local cohort identifier
     * @return the distinct organizations, empty when the course has no auction
     */
    @Query("select distinct a.organizationId from AuctionEntity a where a.courseId = :courseId")
    List<UUID> findOrganizationIdsByCourseId(@Param(COURSE_ID) String courseId);

    /**
     * Lists the scheduled auctions of every course whose opening time has
     * come, nearest scheduled start first, with the identity as tiebreaker.
     * @param now inclusive scheduled-start boundary
     * @return due scheduled auctions in opening order
     */
    @Query("""
            select a from AuctionEntity a
            where a.status = ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus.SCHEDULED
              and a.scheduledStartAt <= :now
            order by a.scheduledStartAt asc, a.id asc
            """)
    List<AuctionEntity> findDueScheduled(@Param(NOW) LocalDateTime now);

    /**
     * Lists the open auctions of every course whose closing time has been
     * reached, oldest closing first, with the identity as tiebreaker
     * (Task-8417). Served by the partial index {@code idx_auction_open_end}.
     * @param now inclusive closing-time boundary
     * @param limit maximum number of auctions of one closing batch
     * @return expired open auctions in closing order
     */
    @Query("""
            select a from AuctionEntity a
            where a.status = ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus.OPEN
              and a.endsAt <= :now
            order by a.endsAt asc, a.id asc
            """)
    List<AuctionEntity> findExpiredOpen(@Param(NOW) LocalDateTime now, Limit limit);

    /**
     * Counts the auctions in a given status (Task-11469 operation gauges).
     * @param status status to count
     * @return number of auctions in that status
     */
    long countByStatus(AuctionStatus status);

    /**
     * Finds the oldest closing time among the open auctions already expired,
     * or {@code null} when none is waiting (Task-11469). Served by the partial
     * index {@code idx_auction_open_end}.
     * @param now inclusive closing-time boundary
     * @return the oldest {@code ends_at} still open, or {@code null}
     */
    @Query("""
            select min(a.endsAt) from AuctionEntity a
            where a.status = ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus.OPEN
              and a.endsAt <= :now
            """)
    LocalDateTime findOldestOverdueEndsAt(@Param(NOW) LocalDateTime now);

    /**
     * Finds the oldest end time among auctions still completing settlement.
     * An auction in {@code RELEASING_LOSERS} counts only while it has an unresolved
     * step, so a fully confirmed one clears the gauge before and after it is closed.
     * Failed settlements have their own operational alert.
     * @return oldest end time, or null when no settlement is active
     */
    @Query("""
            select min(case when a.closedAt is not null and a.closedAt < a.endsAt
                            then a.closedAt else a.endsAt end) from AuctionEntity a
            where a.status in (
              ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus.EVALUATING_WINNER,
              ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus.CONFIRMING_LEDGER,
              ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus.CREDITING_ITEM)
               or (a.status = ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus.RELEASING_LOSERS
                   and exists (select 1 from AuctionSettlementStepEntity s
                               where s.auctionId = a.id
                                 and s.status <> ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepStatus.CONFIRMED))
            """)
    LocalDateTime findOldestIncompleteEndsAt();

    /**
     * Continues {@link #findExpiredOpen} after a given row in the same
     * {@code (ends_at, id)} order, so a closing sweep can move past auctions
     * whose closing keeps failing instead of reading them again first.
     * @param now inclusive closing-time boundary
     * @param afterEndsAt closing time of the last row already processed
     * @param afterId identity of the last row already processed
     * @param limit maximum number of auctions of one closing batch
     * @return the expired open auctions that follow that row, in closing order
     */
    @Query("""
            select a from AuctionEntity a
            where a.status = ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus.OPEN
              and a.endsAt <= :now
              and (a.endsAt > :afterEndsAt or (a.endsAt = :afterEndsAt and a.id > :afterId))
            order by a.endsAt asc, a.id asc
            """)
    List<AuctionEntity> findExpiredOpenAfter(@Param(NOW) LocalDateTime now,
                                             @Param("afterEndsAt") LocalDateTime afterEndsAt,
                                             @Param(LAST_ID) UUID afterId, Limit limit);

    /**
     * Lists the auctions evaluating their winner whose settlement is not
     * registered yet, closed up to a bound, oldest closing first with the
     * identity as tiebreaker (Task-8418). An auction leaves the selection
     * once its winner resolution carries the settlement registration marker.
     * @param bound inclusive closing-moment boundary
     * @param limit maximum number of auctions of one evaluation batch
     * @return auctions awaiting their winner evaluation, in closing order
     */
    @Query("""
            select a from AuctionEntity a
            where a.status = ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus.EVALUATING_WINNER
              and a.closedAt <= :bound
              and not exists (select 1 from AuctionWinnerResolutionEntity r
                              where r.auctionId = a.id and r.organizationId = a.organizationId
                                and r.settlementRegisteredAt is not null)
            order by a.closedAt asc, a.id asc
            """)
    List<AuctionEntity> findAwaitingWinnerEvaluation(@Param(BOUND) LocalDateTime bound, Limit limit);

    /**
     * Continues {@link #findAwaitingWinnerEvaluation} after a given row in the
     * same {@code (closed_at, id)} order, so an evaluation sweep can move past
     * auctions whose evaluation keeps failing (Task-8418).
     * @param bound inclusive closing-moment boundary
     * @param afterClosedAt closing moment of the last row already processed
     * @param afterId identity of the last row already processed
     * @param limit maximum number of auctions of one evaluation batch
     * @return the awaiting auctions that follow that row, in closing order
     */
    @Query("""
            select a from AuctionEntity a
            where a.status = ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus.EVALUATING_WINNER
              and a.closedAt <= :bound
              and (a.closedAt > :afterClosedAt or (a.closedAt = :afterClosedAt and a.id > :afterId))
              and not exists (select 1 from AuctionWinnerResolutionEntity r
                              where r.auctionId = a.id and r.organizationId = a.organizationId
                                and r.settlementRegisteredAt is not null)
            order by a.closedAt asc, a.id asc
            """)
    List<AuctionEntity> findAwaitingWinnerEvaluationAfter(@Param(BOUND) LocalDateTime bound,
                                                          @Param("afterClosedAt") LocalDateTime afterClosedAt,
                                                          @Param(LAST_ID) UUID afterId, Limit limit);

    /**
     * Reads only the winning bid of an auction, without loading it, so a
     * caller can lock the bid before reading the auction.
     * @param id auction identifier
     * @return the winning bid identifier, or empty when none is recorded
     */
    @Query("select a.winnerBidId from AuctionEntity a where a.id = :id")
    Optional<Long> findWinnerBidIdById(@Param("id") UUID id);

    /**
     * Lists the auctions evaluating their winner whose settlement is already
     * registered, closed up to a bound, oldest closing first with the
     * identity as tiebreaker (Task-8418): the ones whose winner settlement
     * can start. An auction leaves the selection when it moves out of
     * {@code EVALUATING_WINNER}.
     * @param bound inclusive closing-moment boundary
     * @param limit maximum number of auctions of one settlement batch
     * @return auctions awaiting the start of their settlement, in closing order
     */
    @Query("""
            select a from AuctionEntity a
            where a.status = ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus.EVALUATING_WINNER
              and a.closedAt <= :bound and a.winnerBidId is not null
              and exists (select 1 from AuctionWinnerResolutionEntity r
                          where r.auctionId = a.id and r.settlementRegisteredAt is not null)
            order by a.closedAt asc, a.id asc
            """)
    List<AuctionEntity> findAwaitingSettlementStart(@Param(BOUND) LocalDateTime bound, Limit limit);

    /**
     * Continues {@link #findAwaitingSettlementStart} after a given row in the
     * same {@code (closed_at, id)} order, so a settlement sweep can move past
     * auctions whose start keeps failing (Task-8418).
     * @param bound inclusive closing-moment boundary
     * @param afterClosedAt closing moment of the last row already processed
     * @param afterId identity of the last row already processed
     * @param limit maximum number of auctions of one settlement batch
     * @return the awaiting auctions that follow that row, in closing order
     */
    @Query("""
            select a from AuctionEntity a
            where a.status = ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus.EVALUATING_WINNER
              and a.closedAt <= :bound and a.winnerBidId is not null
              and (a.closedAt > :afterClosedAt or (a.closedAt = :afterClosedAt and a.id > :afterId))
              and exists (select 1 from AuctionWinnerResolutionEntity r
                          where r.auctionId = a.id and r.settlementRegisteredAt is not null)
            order by a.closedAt asc, a.id asc
            """)
    List<AuctionEntity> findAwaitingSettlementStartAfter(@Param(BOUND) LocalDateTime bound,
                                                         @Param("afterClosedAt") LocalDateTime afterClosedAt,
                                                         @Param(LAST_ID) UUID afterId, Limit limit);

    /**
     * Pages the pre-opening auctions of a course, scheduled ones first by
     * nearest start, then the rest by latest update, with the identity as
     * final tiebreaker.
     * @param organizationId organization the auctions must belong to
     * @param courseId local cohort identifier
     * @param statuses pre-opening states to include
     * @param pageable requested page, unsorted
     * @return one page in schedule order
     */
    @Query("""
            select a from AuctionEntity a
            where a.organizationId = :organizationId and a.courseId = :courseId and a.status in :statuses
            order by case when a.status = ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus.SCHEDULED
                          then 0 else 1 end asc,
                     a.scheduledStartAt asc, a.updatedAt desc, a.id asc
            """)
    Page<AuctionEntity> pageBeforeOpeningBySchedule(@Param(ORGANIZATION_ID) UUID organizationId,
            @Param(COURSE_ID) String courseId,
            @Param(STATUSES) Collection<AuctionStatus> statuses, Pageable pageable);

    /**
     * Pages the pre-opening auctions of a course by latest update.
     * @param organizationId organization the auctions must belong to
     * @param courseId local cohort identifier
     * @param statuses pre-opening states to include
     * @param pageable requested page, unsorted
     * @return one page, most recently updated first
     */
    @Query("""
            select a from AuctionEntity a
            where a.organizationId = :organizationId and a.courseId = :courseId and a.status in :statuses
            order by a.updatedAt desc, a.id asc
            """)
    Page<AuctionEntity> pageBeforeOpeningByUpdate(@Param(ORGANIZATION_ID) UUID organizationId,
            @Param(COURSE_ID) String courseId,
            @Param(STATUSES) Collection<AuctionStatus> statuses, Pageable pageable);

    /**
     * Pages the pre-opening auctions of a course by creation time.
     * @param organizationId organization the auctions must belong to
     * @param courseId local cohort identifier
     * @param statuses pre-opening states to include
     * @param pageable requested page, unsorted
     * @return one page, most recently created first
     */
    @Query("""
            select a from AuctionEntity a
            where a.organizationId = :organizationId and a.courseId = :courseId and a.status in :statuses
            order by a.createdAt desc, a.id asc
            """)
    Page<AuctionEntity> pageBeforeOpeningByCreation(@Param(ORGANIZATION_ID) UUID organizationId,
            @Param(COURSE_ID) String courseId,
            @Param(STATUSES) Collection<AuctionStatus> statuses, Pageable pageable);

    /**
     * Pages the history (ended, closed and cancelled) auctions of a course,
     * most recently finished or cancelled first, with the identity as final
     * tiebreaker. A cancelled auction is ordered by its cancellation time
     * (update time) even if it kept an earlier closing moment; any other
     * auction by its closing moment, falling back to its scheduled end and
     * then to its update time.
     * @param organizationId organization of the caller
     * @param courseId local cohort identifier
     * @param statuses history states to include
     * @param pageable requested page, unsorted
     * @return one page in finished-first order
     */
    @Query("""
            select a from AuctionEntity a
            where a.organizationId = :organizationId and a.courseId = :courseId and a.status in :statuses
            order by coalesce(case when a.status = ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus.CANCELLED
                                   then a.updatedAt else null end,
                              a.closedAt,
                              a.endsAt,
                              a.updatedAt) desc,
                     a.id asc
            """)
    Page<AuctionEntity> pageHistoryByFinished(@Param(ORGANIZATION_ID) UUID organizationId,
            @Param(COURSE_ID) String courseId,
            @Param(STATUSES) Collection<AuctionStatus> statuses, Pageable pageable);

    /**
     * Pages the history auctions of a course by latest update.
     * @param organizationId organization of the caller
     * @param courseId local cohort identifier
     * @param statuses history states to include
     * @param pageable requested page, unsorted
     * @return one page, most recently updated first
     */
    @Query("""
            select a from AuctionEntity a
            where a.organizationId = :organizationId and a.courseId = :courseId and a.status in :statuses
            order by a.updatedAt desc, a.id asc
            """)
    Page<AuctionEntity> pageHistoryByUpdate(@Param(ORGANIZATION_ID) UUID organizationId,
            @Param(COURSE_ID) String courseId,
            @Param(STATUSES) Collection<AuctionStatus> statuses, Pageable pageable);

    /**
     * Pages the history auctions of a course by creation time.
     * @param organizationId organization of the caller
     * @param courseId local cohort identifier
     * @param statuses history states to include
     * @param pageable requested page, unsorted
     * @return one page, most recently created first
     */
    @Query("""
            select a from AuctionEntity a
            where a.organizationId = :organizationId and a.courseId = :courseId and a.status in :statuses
            order by a.createdAt desc, a.id asc
            """)
    Page<AuctionEntity> pageHistoryByCreation(@Param(ORGANIZATION_ID) UUID organizationId,
            @Param(COURSE_ID) String courseId,
            @Param(STATUSES) Collection<AuctionStatus> statuses, Pageable pageable);
}
