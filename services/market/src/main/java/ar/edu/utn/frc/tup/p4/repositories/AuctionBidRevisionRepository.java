package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.AuctionBidRevisionEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Persistence access to confirmed bid revision audit rows. */
public interface AuctionBidRevisionRepository extends JpaRepository<AuctionBidRevisionEntity, Long> {

    /**
     * Lists the immutable revision history of a bid in confirmation order,
     * inside an organization.
     * @param organizationId organization of the bid
     * @param bidId bid identifier
     * @return ordered revision history
     */
    List<AuctionBidRevisionEntity> findByOrganizationIdAndBidIdOrderByRevisionSequenceAsc(UUID organizationId,
            Long bidId);
    /**
     * Counts the confirmed revisions of a bid in its organization.
     * @param organizationId organization of the bid
     * @param bidId bid identifier
     * @return stored revision count
     */
    long countByOrganizationIdAndBidId(UUID organizationId, Long bidId);

    /**
     * Finds the first confirmed revision of a bid, which tells when the bid
     * was confirmed for the first time.
     * @param bidId bid identifier
     * @return earliest revision, or empty when the bid has no audited revision
     */
    Optional<AuctionBidRevisionEntity> findFirstByBidIdOrderByRevisionSequenceAsc(Long bidId);

    /**
     * Finds the greatest confirmed amount in an auction as of a given cutoff
     * time (the final phase start), counting only revisions of bids that are
     * still live. Only revisions confirmed on or before the cutoff count. This
     * yields the frozen visible best for DEC-014.
     * @param auctionId auction identifier
     * @param cutoffInclusive inclusive upper bound for {@code confirmed_at}
     * @param liveStatuses bid states whose revisions still count
     * @return greatest confirmed amount on or before the cutoff, or empty
     */
    @Query("""
            select max(r.confirmedTotalAmount)
            from AuctionBidRevisionEntity r, AuctionBidEntity b
            where b.id = r.bidId
              and r.auctionId = :auctionId
              and r.confirmedAt <= :cutoffInclusive
              and b.status in :liveStatuses
            """)
    Optional<BigDecimal> findMaxLiveAmountByAuctionIdConfirmedUntil(
            @Param("auctionId") UUID auctionId,
            @Param("cutoffInclusive") LocalDateTime cutoffInclusive,
            @Param("liveStatuses") Collection<AuctionBidStatus> liveStatuses);

    /**
     * Finds the greatest confirmed total among the revisions of an auction
     * confirmed strictly before the cutoff (US-8396 T01 / Task-8415). It reads
     * history only: no bid status filter and no join to the bids, so a release
     * or an exclusion after the confirmation never removes a revision.
     * @param auctionId auction identifier
     * @param cutoff exclusive upper bound of {@code confirmed_at}
     * @return greatest confirmed total, or empty when no revision qualifies
     */
    @Query("select max(r.confirmedTotalAmount) from AuctionBidRevisionEntity r "
            + "where r.auctionId = :auctionId and r.confirmedAt < :cutoff")
    Optional<BigDecimal> findMaxConfirmedTotalAmountByAuctionIdAndConfirmedAtBefore(
            @Param("auctionId") UUID auctionId, @Param("cutoff") LocalDateTime cutoff);

    /**
     * Pages every confirmed revision of an auction (first holds and raises,
     * of live, withdrawn and released bids alike), newest first, with the
     * state of its bid and the latest sequence of that bid.
     * @param organizationId organization of the auction
     * @param auctionId auction identifier
     * @param pageable page to read; its sort is ignored
     * @return one page of revisions, by confirmation time then identity, descending
     */
    @Query(value = """
            select r.id as revisionId, b.studentId as studentId, r.confirmedTotalAmount as amount,
                   r.confirmedAt as placedAt, r.revisionSequence as revisionSequence,
                   (select max(r2.revisionSequence) from AuctionBidRevisionEntity r2
                     where r2.bidId = r.bidId) as latestSequence,
                   b.status as bidStatus, b.withdrawnAt as withdrawnAt
            from AuctionBidRevisionEntity r, AuctionBidEntity b
            where b.id = r.bidId
              and r.organizationId = :organizationId
              and r.auctionId = :auctionId
            order by r.confirmedAt desc, r.id desc
            """,
            countQuery = "select count(r) from AuctionBidRevisionEntity r "
                    + "where r.organizationId = :organizationId and r.auctionId = :auctionId")
    Page<AuctionBidHistoryView> pageAuctionHistory(@Param("organizationId") UUID organizationId,
            @Param("auctionId") UUID auctionId, Pageable pageable);
}
