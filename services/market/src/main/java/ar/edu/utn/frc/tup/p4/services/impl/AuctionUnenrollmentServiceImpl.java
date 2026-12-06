package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidExclusionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidAttemptStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidExclusionReason;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidExclusionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionUnenrollmentService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Withdraws an unenrolled student's bids from the open auctions of the cohort
 * (US-8398 T03 / Task-8422, CA3, CA4). Only that student's rows change: the
 * auction, its version and the other bids are left as they are, so the best
 * confirmed offer is recalculated from the remaining bids. Like the archive,
 * it is an internal path with no professor or market availability gate. When
 * a withdrawn bid counted, the visible standings of the auction are refreshed
 * so the best remaining bid becomes the active one (#8412).
 */
@Service
@RequiredArgsConstructor
public class AuctionUnenrollmentServiceImpl implements AuctionUnenrollmentService {

    /**
     * Bid states that still count or may still hold coins: a granted hold or
     * one still in flight. They become {@link AuctionBidStatus#RELEASED}.
     */
    private static final Set<AuctionBidStatus> WITHDRAWABLE = EnumSet.of(AuctionBidStatus.HOLD_REQUESTED,
            AuctionBidStatus.ACTIVE, AuctionBidStatus.OUTBID, AuctionBidStatus.WINNING);

    /** Logger of the unenrollment reaction. */
    private static final Logger LOG = LoggerFactory.getLogger(AuctionUnenrollmentServiceImpl.class);

    /** Auction aggregate persistence. */
    private final AuctionRepository auctions;
    /** Bids of the auctions. */
    private final AuctionBidRepository bids;
    /** Idempotent bid requests of the auctions. */
    private final AuctionBidAttemptRepository attempts;
    /** Persisted bidding exclusions. */
    private final AuctionBidExclusionRepository exclusions;
    /** Visible standings of the auctions. */
    private final AuctionBidStandings standings;
    /** Application time source for the standings. */
    private final Clock clock;

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public int withdrawStudentFromOpenAuctions(UUID organizationId, String courseId, String studentId,
                                               LocalDateTime unenrolledAt) {
        if (organizationId == null || courseId == null || courseId.isBlank() || studentId == null
                || studentId.isBlank()) {
            return 0;
        }
        int withdrawn = 0;
        for (AuctionEntity auction : auctions.findByOrganizationIdAndCourseIdAndStatusForUpdate(
                organizationId, courseId, AuctionStatus.OPEN)) {
            if (withdraw(auction, studentId, unenrolledAt)) {
                withdrawn++;
                LOG.info("Withdrew unenrolled student from open auction: auctionId={}, courseId={}, studentId={}",
                        auction.getId(), courseId, studentId);
            }
        }
        return withdrawn;
    }

    /**
     * Withdraws the student's bid and pending request from one locked open
     * auction, and excludes the student there when it took part in it.
     *
     * @param auction locked open auction
     * @param studentId the unenrolled student
     * @param unenrolledAt time the exclusion takes effect
     * @return true when the student took part in the auction
     */
    private boolean withdraw(AuctionEntity auction, String studentId, LocalDateTime unenrolledAt) {
        UUID auctionId = auction.getId();
        UUID organizationId = auction.getOrganizationId();
        Optional<AuctionBidEntity> bid = bids.findLatestBid(organizationId, auctionId, studentId)
                .filter(found -> found.getStatus() != AuctionBidStatus.REJECTED);
        Optional<AuctionBidEntity> counted = bid.filter(found -> found.getStatus().isConfirmed());
        bid.filter(found -> WITHDRAWABLE.contains(found.getStatus()))
                .ifPresent(found -> found.setStatus(AuctionBidStatus.RELEASED));
        if (counted.isPresent()) {
            bids.flush();
            standings.refresh(auction, LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS));
        }
        boolean pendingRequest = attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(
                        organizationId, auctionId, studentId, AuctionBidAttemptStatus.PENDING)
                .map(attempt -> {
                    attempt.reject();
                    return true;
                })
                .orElse(false);
        boolean tookPart = bid.isPresent() || pendingRequest;
        if (tookPart && exclusions.findByOrganizationIdAndAuctionIdAndStudentId(
                organizationId, auctionId, studentId).isEmpty()) {
            exclusions.save(AuctionBidExclusionEntity.exclude(organizationId, auctionId, studentId,
                    AuctionBidExclusionReason.UNENROLLED, unenrolledAt));
        }
        return tookPart;
    }
}
