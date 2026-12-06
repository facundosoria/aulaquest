package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.AuctionSettlementStepEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence access to auction settlement steps (US #8397, Task #12132).
 * The queries over unresolved steps take the resolved status as a parameter
 * so they match the partial indexes of V18.
 */
public interface AuctionSettlementStepRepository extends JpaRepository<AuctionSettlementStepEntity, Long> {

    /** Named query parameter for the resolved status. */
    String RESOLVED_PARAM = "resolved";

    /** Named query parameter for the settlement step type. */
    String STEP_TYPE_PARAM = "stepType";

    /** Named query parameter for several settlement step types. */
    String STEP_TYPES_PARAM = "stepTypes";

    /**
     * Finds a step within its auction organization.
     * @param organizationId organization of the auction
     * @param id step identifier
     * @return matching step, or empty
     */
    Optional<AuctionSettlementStepEntity> findByOrganizationIdAndId(UUID organizationId, Long id);

    /**
     * Lists every step of an auction.
     * @param organizationId organization of the auction
     * @param auctionId auction identifier
     * @return its steps in registration order
     */
    List<AuctionSettlementStepEntity> findByOrganizationIdAndAuctionIdOrderByIdAsc(UUID organizationId, UUID auctionId);

    /**
     * Lists the steps of an auction not in a status.
     * @param organizationId organization of the auction
     * @param auctionId auction identifier
     * @param resolved the resolved status to exclude
     * @return matching steps in registration order
     */
    List<AuctionSettlementStepEntity> findByOrganizationIdAndAuctionIdAndStatusNotOrderByIdAsc(UUID organizationId,
            UUID auctionId,
            AuctionSettlementStepStatus resolved);

    /**
     * Whether the auction has a step of one of the types still to settle: not
     * in the resolved status and not a failed loser charge, which is final
     * (DEC-048, decision D3: the hold is gone and nothing is retried).
     * @param organizationId organization of the auction
     * @param auctionId auction identifier
     * @param stepTypes kinds of step to look at
     * @param resolved the resolved status to exclude
     * @return {@code true} when such a step exists
     */
    @Query("""
            select case when count(s) > 0 then true else false end from AuctionSettlementStepEntity s
            where s.organizationId = :organizationId and s.auctionId = :auctionId
              and s.stepType in :stepTypes and s.status <> :resolved
              and (s.stepType <> ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType.LOSER_CHARGE
                   or s.status <> ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepStatus.FAILED)
            """)
    boolean existsUnsettled(@Param("organizationId") UUID organizationId, @Param("auctionId") UUID auctionId,
            @Param(STEP_TYPES_PARAM) Collection<AuctionSettlementStepType> stepTypes,
            @Param(RESOLVED_PARAM) AuctionSettlementStepStatus resolved);

    /**
     * Lists unresolved steps whose next attempt is due.
     * @param resolved the resolved status to exclude
     * @param now reference moment
     * @param limit maximum number of steps
     * @return due steps, the longest overdue first
     */
    @Query("""
            select s from AuctionSettlementStepEntity s
            where s.status <> :resolved and s.nextAttemptAt <= :now
            order by s.nextAttemptAt asc, s.id asc
            """)
    List<AuctionSettlementStepEntity> findDue(@Param(RESOLVED_PARAM) AuctionSettlementStepStatus resolved,
            @Param("now") LocalDateTime now, Limit limit);

    /**
     * Lists the steps of the given types in any of the given statuses whose
     * next attempt is set and due. A step with no next attempt is never
     * returned.
     * @param stepTypes kinds of step
     * @param statuses statuses to include
     * @param now reference moment
     * @param limit maximum number of steps
     * @return due steps, the longest overdue first
     */
    @Query("""
            select s from AuctionSettlementStepEntity s
            where s.stepType in :stepTypes and s.status in :statuses and s.nextAttemptAt <= :now
            order by s.nextAttemptAt asc, s.id asc
            """)
    List<AuctionSettlementStepEntity> findDueByStatuses(
            @Param(STEP_TYPES_PARAM) Collection<AuctionSettlementStepType> stepTypes,
            @Param("statuses") Collection<AuctionSettlementStepStatus> statuses, @Param("now") LocalDateTime now,
            Limit limit);

    /**
     * Continues {@link #findDueByStatuses} after the last row of a full
     * batch, by keyset on {@code (next_attempt_at, id)}, so a pass visits
     * every step due at its bound however many fail.
     * @param stepTypes kinds of step
     * @param statuses statuses to include
     * @param bound instant the pass started; later due steps wait for the next pass
     * @param afterNextAttemptAt next attempt of the last row of the previous batch
     * @param afterId identity of the last row of the previous batch
     * @param limit maximum number of steps
     * @return due steps after that row, the longest overdue first
     */
    @Query("""
            select s from AuctionSettlementStepEntity s
            where s.stepType in :stepTypes and s.status in :statuses and s.nextAttemptAt <= :bound
              and (s.nextAttemptAt > :afterNextAttemptAt
                   or (s.nextAttemptAt = :afterNextAttemptAt and s.id > :afterId))
            order by s.nextAttemptAt asc, s.id asc
            """)
    List<AuctionSettlementStepEntity> findDueAfterByStatuses(
            @Param(STEP_TYPES_PARAM) Collection<AuctionSettlementStepType> stepTypes,
            @Param("statuses") Collection<AuctionSettlementStepStatus> statuses,
            @Param("bound") LocalDateTime bound, @Param("afterNextAttemptAt") LocalDateTime afterNextAttemptAt,
            @Param("afterId") Long afterId, Limit limit);

    /**
     * Lists the steps of a type in a status and with a last error whose hold
     * was observed with a given reason, the ones to reconcile with that
     * observation. They have no next attempt, so the due queries never return
     * them.
     * @param stepType kind of step
     * @param status status of the step
     * @param lastError error the step failed with
     * @param observationReason reason of the hold's observation
     * @param limit maximum number of steps
     * @return matching steps, the oldest first
     */
    @Query("""
            select s from AuctionSettlementStepEntity s, AuctionHoldReleaseObservationEntity o
            where o.holdId = s.holdId and o.organizationId = s.organizationId
              and s.stepType = :kind and s.status = :status
              and s.lastError = :lastError and o.reason = :observationReason
            order by s.id asc
            """)
    List<AuctionSettlementStepEntity> findFailedByExpiredHold(@Param("kind") AuctionSettlementStepType stepType,
            @Param("status") AuctionSettlementStepStatus status, @Param("lastError") String lastError,
            @Param("observationReason") String observationReason, Limit limit);

    /**
     * Reads only the bid a step settles, without loading the step, so a
     * caller can lock the bid before reading the step.
     * @param organizationId organization of the auction
     * @param id step identifier
     * @return the bid identifier, or empty when the step does not exist in the
     *     organization
     */
    @Query("select s.bidId from AuctionSettlementStepEntity s "
            + "where s.organizationId = :organizationId and s.id = :id")
    Optional<Long> findBidIdByOrganizationIdAndId(@Param("organizationId") UUID organizationId,
            @Param("id") Long id);

    /**
     * Finds the step of a type that settles a bid; a bid belongs to one
     * auction, so there is at most one.
     * @param organizationId organization of the auction
     * @param stepType kind of step
     * @param bidId bid the step settles
     * @return the step, or empty when the bid has none in the organization
     */
    Optional<AuctionSettlementStepEntity> findByOrganizationIdAndStepTypeAndBidId(UUID organizationId,
            AuctionSettlementStepType stepType, Long bidId);

    /**
     * Lists unresolved steps registered before a cutoff.
     * @param resolved the resolved status to exclude
     * @param cutoff registration moment the steps must precede
     * @param limit maximum number of steps
     * @return the oldest unresolved steps first
     */
    @Query("""
            select s from AuctionSettlementStepEntity s
            where s.status <> :resolved and s.createdAt < :cutoff
            order by s.createdAt asc, s.id asc
            """)
    List<AuctionSettlementStepEntity> findPendingOlderThan(@Param(RESOLVED_PARAM) AuctionSettlementStepStatus resolved,
            @Param("cutoff") LocalDateTime cutoff, Limit limit);

    /**
     * Registration moment of the oldest unresolved step of a type.
     * @param stepType kind of step
     * @param resolved the resolved status to exclude
     * @return the moment, or {@code null} when none is unresolved
     */
    @Query("""
            select min(s.createdAt) from AuctionSettlementStepEntity s
            where s.stepType = :stepType and s.status <> :resolved
            """)
    LocalDateTime findOldestUnresolvedCreatedAt(@Param(STEP_TYPE_PARAM) AuctionSettlementStepType stepType,
            @Param(RESOLVED_PARAM) AuctionSettlementStepStatus resolved);

    /**
     * Counts steps still requiring operational action. Cancelled winner steps
     * remain in the audit ledger but must not keep the pending alert active.
     * Unresolved loser steps always count, including on an inconsistent
     * terminal auction, except a failed loser charge, which is final (D3).
     * @param stepType kind of step
     * @param resolved confirmed status
     * @return operationally pending count
     */
    @Query("""
            select count(s) from AuctionSettlementStepEntity s, AuctionEntity a
            where s.auctionId = a.id and s.stepType = :stepType and s.status <> :resolved
              and (s.stepType <> ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType.LOSER_CHARGE
                   or s.status <> ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepStatus.FAILED)
              and (a.status <> ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus.CANCELLED
                   or s.stepType = ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType.LOSER_RELEASE
                   or s.stepType = ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType.LOSER_CHARGE)
            """)
    long countPendingForOperations(@Param(STEP_TYPE_PARAM) AuctionSettlementStepType stepType,
            @Param(RESOLVED_PARAM) AuctionSettlementStepStatus resolved);

    /**
     * Oldest step still requiring action, with the same terminal-cancellation
     * policy as {@link #countPendingForOperations}.
     * @param stepType kind of step
     * @param resolved confirmed status
     * @return registration time, or null when none requires action
     */
    @Query("""
            select min(s.createdAt) from AuctionSettlementStepEntity s, AuctionEntity a
            where s.auctionId = a.id and s.stepType = :stepType and s.status <> :resolved
              and (s.stepType <> ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType.LOSER_CHARGE
                   or s.status <> ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepStatus.FAILED)
              and (a.status <> ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus.CANCELLED
                   or s.stepType = ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType.LOSER_RELEASE
                   or s.stepType = ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType.LOSER_CHARGE)
            """)
    LocalDateTime findOldestPendingForOperations(@Param(STEP_TYPE_PARAM) AuctionSettlementStepType stepType,
            @Param(RESOLVED_PARAM) AuctionSettlementStepStatus resolved);

}
