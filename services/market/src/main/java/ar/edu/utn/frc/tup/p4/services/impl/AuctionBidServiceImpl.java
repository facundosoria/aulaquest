package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldIncreaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionBidRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionBidResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionBidWithdrawalResponseDto;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidAttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionBidAttemptInProgressException;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionBidStudentExcludedException;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.IdempotencyKeyConflictException;
import ar.edu.utn.frc.tup.p4.models.AiCreditOfferRef;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidAttemptStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidExclusionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionBidService;
import ar.edu.utn.frc.tup.p4.services.PurchaseValidationService;
import ar.edu.utn.frc.tup.p4.services.RequestFingerprintService;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Transactional implementation of the bid and withdrawal endpoints (US-8395). */
@Service
@RequiredArgsConstructor
public class AuctionBidServiceImpl implements AuctionBidService {

    /** Bid states whose amount was confirmed by Accounting. */
    private static final Set<AuctionBidStatus> CONFIRMED_STATUSES =
            EnumSet.of(AuctionBidStatus.ACTIVE, AuctionBidStatus.OUTBID, AuctionBidStatus.WINNING);

    /** Description used by the shared idempotency conflict. */
    private static final String CONFLICTING_OPERATION = "una oferta distinta";

    /** Accounting {@code order_type} of a bid hold. */
    static final String AUCTION_BID_ORDER_TYPE = "AUCTION_BID";

    /** Auction aggregate repository. */
    private final AuctionRepository auctionRepository;
    /** Confirmed bids used by admission. */
    private final AuctionBidRepository bidRepository;
    /** Pending and historical bid attempts. */
    private final AuctionBidAttemptRepository attemptRepository;
    /** Persisted student exclusions. */
    private final AuctionBidExclusionRepository exclusionRepository;
    /** Shared market and enrollment guard. */
    private final PurchaseValidationService purchaseValidationService;
    /** Shared canonical request fingerprint helper. */
    private final RequestFingerprintService requestFingerprintService;
    /** Stateless business admission policy. */
    private final AuctionBidAdmissionPolicy admissionPolicy;
    /** Programmatic boundary that permits post-rollback race reads. */
    private final TransactionTemplate transactionTemplate;
    /** Client issuing commands within the auction organization. */
    private final BankHoldClient bankHoldClient;
    /** Lifetime of the hold, until the auction ends plus a margin. */
    private final AuctionHoldTtlPolicy holdTtlPolicy;
    /** Application time source. */
    private final Clock clock;
    /** Withdrawal of a confirmed bid of a blind auction. */
    private final AuctionBidWithdrawalService withdrawalService;

    /** {@inheritDoc} */
    @Override
    @SuppressWarnings("PMD.PreserveStackTrace")
    public AuctionBidResponseDto register(UUID organizationId, String courseId, UUID auctionId, String studentId,
                                          AuctionBidRequestDto request) {
        String student = studentId == null ? null : studentId.trim();
        purchaseValidationService.validateStudentCanPurchase(courseId, student);
        String fingerprint = fingerprint(student, courseId, auctionId, request.amount());
        Optional<AuctionBidResponseDto> replay = findReplay(organizationId, courseId, auctionId, student,
                request.idempotencyKey(), fingerprint);
        if (replay.isPresent()) {
            return replay.get();
        }

        try {
            return transactionTemplate.execute(status -> registerInTransaction(
                    organizationId, courseId, auctionId, student, request, fingerprint));
        } catch (DataIntegrityViolationException ex) {
            Optional<AuctionBidResponseDto> racedReplay = findReplay(organizationId, courseId, auctionId, student,
                    request.idempotencyKey(), fingerprint);
            if (racedReplay.isPresent()) {
                return racedReplay.get();
            }
            if (attemptRepository.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(
                    organizationId, auctionId, student, AuctionBidAttemptStatus.PENDING).isPresent()) {
                throw new AuctionBidAttemptInProgressException(auctionId);
            }
            throw ex;
        }
    }

    private AuctionBidResponseDto registerInTransaction(UUID organizationId, String courseId, UUID auctionId,
            String student, AuctionBidRequestDto request, String fingerprint) {
        AuctionEntity auction = findAuction(organizationId, courseId, auctionId);
        if (exclusionRepository.findByOrganizationIdAndAuctionIdAndStudentId(organizationId, auctionId, student)
                .isPresent()) {
            throw new AuctionBidStudentExcludedException(auctionId);
        }
        Optional<AuctionBidResponseDto> replay = findReplay(auction, student, request.idempotencyKey(), fingerprint);
        if (replay.isPresent()) {
            return replay.get();
        }
        if (attemptRepository.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(
                organizationId, auctionId, student, AuctionBidAttemptStatus.PENDING).isPresent()) {
            throw new AuctionBidAttemptInProgressException(auctionId);
        }

        Optional<AuctionBidEntity> ownBid = bidRepository.findLiveBidForUpdate(organizationId, auctionId, student);
        if (ownBid.filter(bid -> !bid.getStatus().isConfirmed()).isPresent()) {
            throw new AuctionBidAttemptInProgressException(auctionId);
        }
        boolean reEntry = ownBid.isEmpty() && isReEntry(auction, student);
        BigDecimal bestConfirmed = bidRepository
                .findMaxAmountByOrganizationIdAndAuctionIdAndStatusIn(organizationId, auctionId, CONFIRMED_STATUSES)
                .orElse(null);
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        admissionPolicy.admit(auction, now, request.amount(), ownBid.orElse(null), bestConfirmed);

        AuctionBidAttemptEntity saved = attemptRepository.saveAndFlush(AuctionBidAttemptEntity.pending(
                organizationId, auctionId, student, request.amount(), request.idempotencyKey(), fingerprint, now));
        if (ownBid.isPresent()) {
            requestIncrease(auction, student, request, ownBid.get());
        } else {
            requestFirstHold(auction, student, request, reEntry);
        }
        return toResponse(saved, sealedAt(auction, saved.getCreatedAt()));
    }

    /**
     * Tells whether the student, who has no live bid, is entering again after
     * withdrawing one. A row that is not live is a re-entry only when the
     * auction lets a withdrawn bidder bid again; otherwise it keeps answering
     * today's conflict, so the rule never depends only on the exclusion row.
     * The new entry also waits until the refund of the withdrawal settled, so
     * a student never has two holds in flight.
     *
     * @param auction auction receiving the request
     * @param student requesting student
     * @return true when the student has a withdrawn entry whose refund is settled
     */
    private boolean isReEntry(AuctionEntity auction, String student) {
        Optional<AuctionBidEntity> latest = bidRepository.findLatestBid(auction.getOrganizationId(),
                auction.getId(), student);
        if (latest.isPresent() && (!auction.isAllowRebidAfterWithdrawal()
                || latest.get().getStatus() == AuctionBidStatus.WITHDRAWN)) {
            throw new AuctionBidAttemptInProgressException(auction.getId());
        }
        return latest.isPresent();
    }

    /**
     * Issues the increase of the hold backing the student's confirmed bid: no
     * bid row is created or changed here, because the new total is confirmed
     * only by the asynchronous {@code HOLD_INCREASED} answer.
     *
     * @param auction auction receiving the request
     * @param student requesting student
     * @param request requested total
     * @param ownBid student's confirmed bid
     */
    private void requestIncrease(AuctionEntity auction, String student, AuctionBidRequestDto request,
            AuctionBidEntity ownBid) {
        if (ownBid.getHoldId() == null || ownBid.getHoldId().isBlank()) {
            // Invariant: a confirmed bid only exists after Accounting granted its hold.
            throw new AuctionBidAttemptInProgressException(auction.getId());
        }
        bankHoldClient.increaseHold(
                SagaRouting.auctionBid(ownBid.getId(), student, auction.getCourseId(), auction.getOrganizationId()),
                new BankHoldIncreaseRequestDto(ownBid.getHoldId(), request.amount()));
    }

    /**
     * Creates a new bid row for the student's entry and requests the hold that
     * backs it. A re-entry is a row of its own with its own Accounting
     * {@code order_id}; the first entry keeps the auction id.
     *
     * @param auction auction receiving the request
     * @param student requesting student
     * @param request requested total
     * @param reEntry whether the student is entering again after a withdrawal
     */
    private void requestFirstHold(AuctionEntity auction, String student, AuctionBidRequestDto request,
            boolean reEntry) {
        long ttlSeconds = holdTtlPolicy.ttlSeconds(auction.getId(), auction.getEndsAt(), LocalDateTime.now(clock));
        AuctionBidEntity entry = reEntry ? AuctionBidEntity.reenter(auction, student, request.amount())
                : AuctionBidEntity.place(auction, student, request.amount());
        AuctionBidEntity bid = bidRepository.saveAndFlush(entry);
        Optional<AiCreditsLotReference> lot = aiCreditsLotReference(auction);
        bankHoldClient.requestHold(
                SagaRouting.auctionBid(bid.getId(), student, auction.getCourseId(), auction.getOrganizationId()),
                new BankHoldRequestDto(entry.getHoldOrderId().toString(), student, auction.getCourseId(),
                        AUCTION_BID_ORDER_TYPE, request.amount(),
                        ttlSeconds,
                        lot.map(AiCreditsLotReference::offerId).orElse(null),
                        lot.map(AiCreditsLotReference::creditsQuantity).orElse(null)));
    }

    /**
     * Purchase reference of an AI credits lot (tpi-market#375, B8): Accounting
     * only refunds an undelivered AI credits charge whose hold carries
     * {@code offer_id}, and it stores that field only on hold creation, so
     * every entry hold of such a lot carries it together with
     * {@code credits_quantity}, taken from the immutable item snapshot. Other
     * lots, and an AI credits lot without a source offer or quantity (its
     * settlement fails with nothing reserved), carry none.
     *
     * @param auction auction receiving the bid
     * @return the lot's purchase reference, when it has one
     */
    static Optional<AiCreditsLotReference> aiCreditsLotReference(AuctionEntity auction) {
        AuctionItemSnapshot snapshot = auction.getItemSnapshot();
        if (snapshot == null || snapshot.getItemType() != ItemType.AI_CREDITS
                || auction.getSourceOfferId() == null || snapshot.getCreditsQuantity() == null
                || auction.getSourceOfferId() <= 0 || snapshot.getCreditsQuantity() <= 0) {
            return Optional.empty();
        }
        return Optional.of(new AiCreditsLotReference(AiCreditOfferRef.of(auction.getSourceOfferId()),
                snapshot.getCreditsQuantity()));
    }

    /**
     * {@code offer_id} and {@code credits_quantity} of an AI credits lot hold.
     *
     * @param offerId canonical decimal offer reference
     * @param creditsQuantity credits of the lot
     */
    record AiCreditsLotReference(String offerId, Integer creditsQuantity) {
    }

    private Optional<AuctionBidResponseDto> findReplay(UUID organizationId, String courseId, UUID auctionId,
            String student, String key, String fingerprint) {
        return attemptRepository
                .findByOrganizationIdAndAuctionIdAndStudentIdAndIdempotencyKey(organizationId, auctionId, student, key)
                .map(attempt -> replayOrConflict(findAuction(organizationId, courseId, auctionId), attempt, key,
                        fingerprint));
    }

    private Optional<AuctionBidResponseDto> findReplay(AuctionEntity auction, String student,
            String key, String fingerprint) {
        return attemptRepository.findByOrganizationIdAndAuctionIdAndStudentIdAndIdempotencyKey(
                        auction.getOrganizationId(), auction.getId(), student, key)
                .map(attempt -> replayOrConflict(auction, attempt, key, fingerprint));
    }

    private AuctionBidResponseDto replayOrConflict(AuctionEntity auction, AuctionBidAttemptEntity attempt,
            String key, String fingerprint) {
        if (!fingerprint.equals(attempt.getRequestFingerprint())) {
            throw new IdempotencyKeyConflictException(key, CONFLICTING_OPERATION);
        }
        return toResponse(attempt, sealedAt(auction, attempt.getCreatedAt()));
    }

    /** {@inheritDoc} */
    @Override
    public AuctionBidWithdrawalResponseDto withdraw(UUID organizationId, String courseId, UUID auctionId,
                                                    String studentId) {
        return withdrawalService.withdraw(organizationId, courseId, auctionId, studentId);
    }

    private AuctionEntity findAuction(UUID organizationId, String courseId, UUID auctionId) {
        return auctionRepository.findByOrganizationIdAndIdAndCourseId(organizationId, auctionId, courseId)
                .orElseThrow(() -> new AuctionNotFoundException(String.format(
                        "La subasta con id '%s' no existe en el curso '%s'.", auctionId, courseId)));
    }

    private String fingerprint(String student, String courseId, UUID auctionId, BigDecimal amount) {
        return requestFingerprintService.fingerprintContribution(
                student, courseId + "/auctions/" + auctionId, 0L, amount);
    }

    private static boolean sealedAt(AuctionEntity auction, LocalDateTime createdAt) {
        return auction.getMode() == AuctionMode.BLIND
                || auction.getFinalPhaseMinutes() != null && auction.getEndsAt() != null
                && AuctionQueryService.isVisibleFinalPhase(auction, createdAt);
    }

    private static AuctionBidResponseDto toResponse(AuctionBidAttemptEntity attempt, boolean sealedPhase) {
        return new AuctionBidResponseDto(attempt.getId(), attempt.getAuctionId(), attempt.getStatus(),
                attempt.getRequestedTotalAmount(), sealedPhase, attempt.getCreatedAt());
    }
}
