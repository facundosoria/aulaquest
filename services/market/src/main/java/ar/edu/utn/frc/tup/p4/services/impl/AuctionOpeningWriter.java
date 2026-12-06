package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.BaseTemplateRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionNoticePublisher;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.UUID;

/**
 * Short database transaction opening one scheduled auction (US-8394 T03).
 * Every check runs before the first change, so a rejection leaves the row
 * and its version untouched; the stored item snapshot is frozen as is.
 */
@Component
@RequiredArgsConstructor
public class AuctionOpeningWriter {

    /** Auction aggregate persistence. */
    private final AuctionRepository auctions;
    /** Active base templates only. */
    private final BaseTemplateRepository templates;
    /** One instant for the whole opening window. */
    private final Clock clock;
    /** Records the AUCTION_OPENED notice with the opening (US-8395 / Task-11471). */
    private final AuctionNoticePublisher notices;
    /** Maximum hold lifetime a bid of the auction may need. */
    private final AuctionHoldTtlPolicy holdTtlPolicy;

    /** Result of one opening attempt. */
    public enum Outcome {
        /** The auction moved to {@code OPEN}. */
        OPENED,
        /** It is no longer the due scheduled auction the sweep read; nothing to do. */
        SKIPPED,
        /** The base template of the lot is inactive or deleted; it stays scheduled. */
        TEMPLATE_INACTIVE,
        /** The full duration from now ends after the cohort cutoff; it stays scheduled. */
        WINDOW_EXPIRED,
        /** The duration needs a bid hold longer than the maximum; it stays scheduled. */
        HOLD_TTL_EXCEEDED
    }

    /**
     * Opens the auction when it is still the due scheduled auction the sweep
     * read and passes the template and window checks. {@code starts_at} is
     * the actual opening and {@code ends_at} adds the full duration to it.
     * A concurrent run that already changed the row makes the flush fail
     * with an optimistic locking exception, which rolls this one back.
     * @param auctionId auction identifier
     * @param expectedVersion version the sweep read
     * @param cutoff cohort cutoff resolved before the transaction
     * @return what happened to the auction
     */
    @Transactional
    public Outcome open(UUID auctionId, long expectedVersion, LocalDateTime cutoff) {
        Objects.requireNonNull(cutoff, "The cohort cutoff must be resolved before the write transaction");
        LocalDateTime now = LocalDateTime.now(clock);
        AuctionEntity auction = auctions.findById(auctionId).orElse(null);
        if (auction == null || auction.getStatus() != AuctionStatus.SCHEDULED
                || !Objects.equals(auction.getVersion(), expectedVersion)
                || auction.getScheduledStartAt().isAfter(now)) {
            return Outcome.SKIPPED;
        }
        AuctionItemSnapshot snapshot = auction.getItemSnapshot();
        if (snapshot == null
                || templates.findByTemplateIdAndActiveTrueAndDeletedFalse(snapshot.getTemplateId()).isEmpty()) {
            return Outcome.TEMPLATE_INACTIVE;
        }
        LocalDateTime endsAt = now.plusMinutes(auction.getDurationMinutes());
        if (endsAt.isAfter(cutoff)) {
            return Outcome.WINDOW_EXPIRED;
        }
        if (holdTtlPolicy.exceedsMax(auction.getDurationMinutes())) {
            return Outcome.HOLD_TTL_EXCEEDED;
        }
        auction.transitionTo(AuctionStatus.OPEN);
        auction.setStartsAt(now);
        auction.setEndsAt(endsAt);
        auctions.saveAndFlush(auction);
        notices.opened(auction);
        return Outcome.OPENED;
    }
}
