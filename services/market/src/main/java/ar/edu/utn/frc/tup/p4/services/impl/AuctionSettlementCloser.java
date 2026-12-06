package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionCancelCause;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementAdminActionType;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionSettlementAdminActionRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionNoticePublisher;
import ar.edu.utn.frc.tup.p4.services.AuctionSettlementLedger;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionSettlementRetryMetrics.ClosureOutcome;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Closes an auction whose settlement is complete (US #8397, Task #8419;
 * decision D2.3): from {@code RELEASING_LOSERS}, when every step is confirmed
 * ({@code allResolved}) the auction becomes {@code CLOSED}. An auction the
 * administrator cancelled (D2.4) is releasing every hold as cancelled, and
 * becomes {@code CANCELLED} when every release is confirmed, whatever its
 * winner steps say.
 *
 * <p>It joins the caller's transaction, so the answer that confirms the last
 * step closes the auction with it; the closing sweep calls it for the rest. The
 * auction row is locked first, so two answers that confirm the last two steps
 * at once close it once. It is idempotent: an auction in any other state is
 * left as it is.</p>
 */
@Component
@RequiredArgsConstructor
public class AuctionSettlementCloser {

    /** Logger instance. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AuctionSettlementCloser.class);

    /** Auctions, locked to close them. */
    private final AuctionRepository auctions;

    /** Ledger that tells whether the settlement is complete. */
    private final AuctionSettlementLedger ledger;

    /** Administrator decisions, to tell a cancellation from a regular settlement. */
    private final AuctionSettlementAdminActionRepository adminActions;

    /** Closing metrics. */
    private final AuctionSettlementRetryMetrics metrics;
    /** Durable result outbox, committed together with the terminal state. */
    private final AuctionNoticePublisher notices;

    /**
     * Closes the auction when its settlement is complete.
     *
     * @param auctionId auction identifier
     * @return what the call did; {@code NOT_READY} when nothing changed
     */
    @Transactional
    public ClosureOutcome closeIfSettled(UUID auctionId) {
        AuctionEntity auction = auctions.findByIdForUpdate(auctionId).orElse(null);
        if (auction == null || auction.getStatus() != AuctionStatus.RELEASING_LOSERS) {
            return ClosureOutcome.NOT_READY;
        }
        // The organization comes from the locked auction: the sweep selects by state,
        // across organizations.
        UUID organizationId = auction.getOrganizationId();
        boolean cancelling = adminActions.existsByOrganizationIdAndAuctionIdAndAction(organizationId, auctionId,
                AuctionSettlementAdminActionType.CANCEL);
        AuctionStatus target = cancelling ? AuctionStatus.CANCELLED : AuctionStatus.CLOSED;
        boolean settled = cancelling ? ledger.allReleasesResolved(organizationId, auctionId)
                : ledger.allResolved(organizationId, auctionId);
        if (!settled) {
            return ClosureOutcome.NOT_READY;
        }
        auction.transitionTo(target);
        auctions.saveAndFlush(auction);
        if (cancelling) {
            notices.cancelled(auction, AuctionCancelCause.ADMINISTRATIVE);
        } else {
            notices.closed(auction);
        }
        LOGGER.info("Auction {} settlement complete, auction {}", auctionId, target);
        ClosureOutcome outcome = cancelling ? ClosureOutcome.CANCELLED : ClosureOutcome.CLOSED;
        metrics.recordClosure(outcome);
        return outcome;
    }
}
