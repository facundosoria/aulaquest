package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Persistence access to auction bids, keyed by their saga id (DEC-038). */
public interface AuctionBidRepository extends JpaRepository<AuctionBidEntity, Long> {

    /** Named parameter of the organization in the bid queries. */
    String ORGANIZATION_ID = "organizationId";

    /** Named parameter of the auction in the bid queries. */
    String AUCTION_ID = "auctionId";

    /**
     * Loads settlement candidates within their organization.
     * @param organizationId organization of the auction
     * @param ids requested bid identifiers
     * @return matching bids
     */
    List<AuctionBidEntity> findByOrganizationIdAndIdIn(UUID organizationId, Collection<Long> ids);

    /**
     * Finds the live bid of a student on an auction of an organization: the
     * entry that was not withdrawn, of which a student has at most one.
     * @param organizationId organization of the auction
     * @param auctionId auction identifier
     * @param studentId bidding student
     * @return the live bid, or empty when the student has not bid or withdrew it
     */
    @Query("""
            select b from AuctionBidEntity b
            where b.organizationId = :organizationId and b.auctionId = :auctionId and b.studentId = :studentId
              and b.withdrawnAt is null
            """)
    Optional<AuctionBidEntity> findLiveBid(@Param(ORGANIZATION_ID) UUID organizationId,
            @Param(AUCTION_ID) UUID auctionId, @Param("studentId") String studentId);

    /**
     * Finds the live bid of a student on an auction of an organization and
     * locks its row, so a withdrawal, a concurrent request and a late hold
     * answer cannot interleave (US-8395, Task-8413). A row that was withdrawn
     * after waiting for the lock is no longer live, so it is not returned.
     * @param organizationId organization of the auction
     * @param auctionId auction identifier
     * @param studentId bidding student
     * @return the locked live bid, or empty when the student has none
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select b from AuctionBidEntity b
            where b.organizationId = :organizationId and b.auctionId = :auctionId and b.studentId = :studentId
              and b.withdrawnAt is null
            """)
    Optional<AuctionBidEntity> findLiveBidForUpdate(
            @Param(ORGANIZATION_ID) UUID organizationId, @Param(AUCTION_ID) UUID auctionId,
            @Param("studentId") String studentId);

    /**
     * Finds the latest entry of a student on an auction of an organization, the
     * one with the highest id, withdrawn or not. It is the live bid when the
     * student has one; otherwise the last one the student withdrew.
     * @param organizationId organization of the auction
     * @param auctionId auction identifier
     * @param studentId bidding student
     * @return the latest bid, or empty when the student never bid
     */
    @Query("""
            select b from AuctionBidEntity b
            where b.organizationId = :organizationId and b.auctionId = :auctionId and b.studentId = :studentId
              and b.id = (select max(x.id) from AuctionBidEntity x
                          where x.organizationId = :organizationId and x.auctionId = :auctionId
                            and x.studentId = :studentId)
            """)
    Optional<AuctionBidEntity> findLatestBid(@Param(ORGANIZATION_ID) UUID organizationId,
            @Param(AUCTION_ID) UUID auctionId, @Param("studentId") String studentId);

    /**
     * Finds the entry of a student whose hold was requested with an Accounting
     * {@code order_id}. A re-entry has an order id of its own; the first entry
     * of every student of an auction shares the auction id, so the student
     * tells them apart.
     * @param holdOrderId Accounting {@code order_id} of the hold
     * @param studentId bidding student
     * @return the bid, or empty when the student has no entry with that order id
     */
    Optional<AuctionBidEntity> findByHoldOrderIdAndStudentId(UUID holdOrderId, String studentId);

    /**
     * Finds the greatest confirmed amount in an auction of an organization,
     * excluding hold and terminal states.
     * @param organizationId organization of the auction
     * @param auctionId auction identifier
     * @param statuses confirmed states considered by admission
     * @return greatest confirmed amount, or empty when no confirmed bid exists
     */
    @Query("""
            select max(b.amount) from AuctionBidEntity b
            where b.organizationId = :organizationId and b.auctionId = :auctionId and b.status in :statuses
            """)
    Optional<BigDecimal> findMaxAmountByOrganizationIdAndAuctionIdAndStatusIn(
            @Param(ORGANIZATION_ID) UUID organizationId, @Param(AUCTION_ID) UUID auctionId,
            @Param("statuses") Collection<AuctionBidStatus> statuses);

    /**
     * Finds, in one grouped query, the highest amount per auction among
     * the bids of an organization in the given states; an auction without such
     * a bid is absent from the result (US-8396 T01 / Task-8415).
     * @param organizationId organization of the auctions
     * @param auctionIds auctions to look up
     * @param statuses bid states that count; callers pass
     *                 {@link AuctionBidStatus#confirmed()}
     * @return one row per auction that has at least one bid in those states
     */
    @Query("select b.auctionId as auctionId, max(b.amount) as amount from AuctionBidEntity b "
            + "where b.organizationId = :organizationId and b.auctionId in :auctionIds "
            + "and b.status in :statuses group by b.auctionId")
    List<AuctionBestBidView> findBestAmounts(@Param(ORGANIZATION_ID) UUID organizationId,
                                             @Param("auctionIds") Collection<UUID> auctionIds,
                                             @Param("statuses") Collection<AuctionBidStatus> statuses);

    /**
     * Reads the current bid of every student of an auction, one row per
     * student: the live entry (a raise updates the bid in place, so earlier
     * totals are never rows). Withdrawn entries, which stay as history next to
     * a later one, and the bids of excluded students never count.
     * @param organizationId organization of the auction
     * @param auctionId auction identifier
     * @param statuses bid states that count
     * @return the current bids, in no particular order
     */
    @Query("""
            select b.id as bidId, b.studentId as studentId, b.amount as amount,
                   coalesce((select max(r.confirmedAt) from AuctionBidRevisionEntity r where r.bidId = b.id),
                            b.createdAt) as placedAt
            from AuctionBidEntity b
            where b.organizationId = :organizationId and b.auctionId = :auctionId
              and b.status in :statuses and b.withdrawnAt is null
              and (b.status <> ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus.RELEASED
                   or exists (select 1 from AuctionSettlementStepEntity s
                              where s.organizationId = b.organizationId and s.auctionId = b.auctionId
                                and s.bidId = b.id and s.stepType in (
                                    ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType.LOSER_RELEASE,
                                    ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType.LOSER_CHARGE)))
              and not exists (select 1 from AuctionBidExclusionEntity x
                              where x.auctionId = b.auctionId and x.studentId = b.studentId)
            """)
    List<AuctionRankingRow> findRankingRows(@Param(ORGANIZATION_ID) UUID organizationId,
                                            @Param(AUCTION_ID) UUID auctionId,
                                            @Param("statuses") Collection<AuctionBidStatus> statuses);

    /**
     * Finds the bid holding an Accounting hold, for hold events without a
     * {@code correlationId}.
     * @param holdId Accounting hold identifier
     * @return the bid, or empty when no bid holds it
     */
    Optional<AuctionBidEntity> findByHoldId(String holdId);

    /**
     * Loads a bid of an organization without a lock.
     * @param organizationId organization of the bid
     * @param id bid identifier
     * @return the bid, or empty when it does not exist in the organization
     */
    Optional<AuctionBidEntity> findByOrganizationIdAndId(UUID organizationId, Long id);

    /**
     * Indicates whether an auction has a bid in any of the given states; the
     * closing job asks with {@link AuctionBidStatus#confirmed()} (Task-8417).
     * @param auctionId auction identifier
     * @param statuses bid states that count
     * @return true when at least one bid of the auction is in one of them
     */
    boolean existsByAuctionIdAndStatusIn(UUID auctionId, Collection<AuctionBidStatus> statuses);

    /**
     * Lists the bids of an auction in the given states, oldest first, so a
     * cancellation releases them in a stable order (US-8398).
     * @param organizationId organization of the auction
     * @param auctionId auction identifier
     * @param statuses bid states to include
     * @return the matching bids ordered by id
     */
    List<AuctionBidEntity> findByOrganizationIdAndAuctionIdAndStatusInOrderByIdAsc(UUID organizationId,
            UUID auctionId, Collection<AuctionBidStatus> statuses);

    /**
     * Loads a bid of an organization taking a row lock held until the
     * transaction ends. Release observations and loser release dispatches take
     * it first, before any read, so the two never run at the same time for one
     * bid (US #8397, Task #8419). The bid is never modified through it.
     * @param organizationId organization of the bid
     * @param id bid identifier
     * @return the locked bid, or empty when it does not exist in the organization
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from AuctionBidEntity b where b.organizationId = :organizationId and b.id = :id")
    Optional<AuctionBidEntity> findByOrganizationIdAndIdForUpdate(@Param(ORGANIZATION_ID) UUID organizationId,
            @Param("id") Long id);
}
