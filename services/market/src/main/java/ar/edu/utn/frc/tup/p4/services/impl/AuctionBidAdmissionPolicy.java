package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidRevisionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionBidAdmissionException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionPhase;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRevisionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;

/**
 * Admission rules for a requested auction-bid total (US-8395, US-8396).
 * Uses {@link AuctionPhasePolicy} to resolve the phase and applies the
 * corresponding validation rules per phase (US-8396 T01, DEC-014). The final
 * blind phase reads the audited bid revisions to resolve the frozen visible
 * best and whether the student took part in the visible phase.
 */
@Component
@RequiredArgsConstructor
@SuppressWarnings("PMD.GodClass")
public class AuctionBidAdmissionPolicy {

    /** Database precision of auction monetary columns. */
    private static final int AMOUNT_PRECISION = 19;

    /** Database scale of auction monetary columns. */
    private static final int AMOUNT_SCALE = 2;

    /** Maximum digits before the decimal separator in NUMERIC(19,2). */
    private static final int INTEGER_DIGITS = AMOUNT_PRECISION - AMOUNT_SCALE;

    /** Stable parameter name for a requested amount. */
    private static final String AMOUNT_PARAM = "amount";

    /** Stable parameter name for the student's confirmed amount. */
    private static final String OWN_CONFIRMED_PARAM = "ownConfirmedAmount";

    /** Stable parameter name for a computed minimum amount. */
    private static final String MINIMUM_PARAM = "minimum";

    /** Access to confirmed bid revisions for the final-phase rules (DEC-014). */
    private final AuctionBidRevisionRepository revisionRepository;

    /**
     * Requires a bid total to satisfy the auction window and its current phase.
     *
     * @param auction auction whose rules are applied
     * @param now current UTC local date-time from the caller's injected clock
     * @param requestedAmount requested total amount
     * @param ownBid student's bid, or {@code null} for a first bid; only a
     *               confirmed bid counts as the student's confirmed total
     * @param bestConfirmedAmount best confirmed total, or {@code null} when
     *                            no bid exists
     * @return phase facts needed by the caller after admission
     */
    public AuctionBidAdmission admit(AuctionEntity auction, LocalDateTime now, BigDecimal requestedAmount,
                                     AuctionBidEntity ownBid, BigDecimal bestConfirmedAmount) {
        if (auction == null || now == null) {
            throw new IllegalArgumentException("Auction and current time are required");
        }
        requireOpenWindow(auction, now);
        requireAmountShape(requestedAmount);

        AuctionBidEntity confirmedOwnBid = ownBid != null && ownBid.getStatus() != null
                && ownBid.getStatus().isConfirmed() ? ownBid : null;
        BigDecimal ownConfirmedAmount = confirmedOwnBid == null ? null : confirmedOwnBid.getAmount();

        AuctionPhase phase = AuctionPhasePolicy.phaseAt(auction, now);
        switch (phase) {
            case VISIBLE -> requireVisibleAmount(auction, requestedAmount, ownConfirmedAmount, bestConfirmedAmount);
            case FINAL_BLIND -> requireFinalBlindAmount(auction, requestedAmount, confirmedOwnBid);
            case BLIND -> requireBlindAmount(auction, requestedAmount, ownConfirmedAmount);
            default -> throw new IllegalStateException("Unexpected auction phase: " + phase);
        }
        return new AuctionBidAdmission(phase.hidesOtherBids());
    }

    /**
     * Requires OPEN status and the half-open interval starts_at <= now < ends_at.
     * @param auction auction whose window is checked
     * @param now current UTC local date-time
     */
    private static void requireOpenWindow(AuctionEntity auction, LocalDateTime now) {
        if (auction.getStatus() != AuctionStatus.OPEN) {
            reject(HttpStatus.CONFLICT, MarketErrorCode.MARKET_AUCTION_BID_NOT_OPEN,
                    params("status", auction.getStatus()),
                    "La subasta no está abierta para recibir ofertas.");
        }
        if (auction.getStartsAt() == null || now.isBefore(auction.getStartsAt())) {
            reject(HttpStatus.CONFLICT, MarketErrorCode.MARKET_AUCTION_BID_NOT_STARTED,
                    params("startsAt", auction.getStartsAt()),
                    "La subasta todavía no comenzó.");
        }
        if (auction.getEndsAt() == null || !now.isBefore(auction.getEndsAt())) {
            reject(HttpStatus.CONFLICT, MarketErrorCode.MARKET_AUCTION_BID_ENDED,
                    params("endsAt", auction.getEndsAt()),
                    "La subasta ya finalizó.");
        }
    }

    /**
     * Requires a positive value representable by NUMERIC(19,2), without rounding.
     * @param amount requested total amount
     */
    private static void requireAmountShape(BigDecimal amount) {
        if (amount == null) {
            reject(HttpStatus.BAD_REQUEST, MarketErrorCode.MARKET_AUCTION_BID_AMOUNT_REQUIRED,
                    Map.of(), "El monto de la oferta es obligatorio.");
        }
        if (amount.signum() <= 0) {
            reject(HttpStatus.BAD_REQUEST, MarketErrorCode.MARKET_AUCTION_BID_AMOUNT_NOT_POSITIVE,
                    params(AMOUNT_PARAM, amount), "El monto de la oferta debe ser mayor que cero.");
        }
        if (amount.scale() > AMOUNT_SCALE) {
            reject(HttpStatus.BAD_REQUEST, MarketErrorCode.MARKET_AUCTION_BID_AMOUNT_SCALE_INVALID,
                    params(AMOUNT_PARAM, amount, "maxScale", AMOUNT_SCALE),
                    "El monto de la oferta admite como máximo dos decimales.");
        }
        if (amount.precision() - amount.scale() > INTEGER_DIGITS) {
            reject(HttpStatus.BAD_REQUEST, MarketErrorCode.MARKET_AUCTION_BID_AMOUNT_PRECISION_INVALID,
                    params(AMOUNT_PARAM, amount, "precision", AMOUNT_PRECISION, "scale", AMOUNT_SCALE),
                    "El monto de la oferta excede el máximo permitido.");
        }
    }

    /**
     * VISIBLE phase: a first bid must reach the base; every bid must beat the
     * best confirmed bid plus the increment.
     * @param auction auction whose increment is applied
     * @param requestedAmount requested total amount
     * @param ownConfirmedAmount student's confirmed total, if any
     * @param bestConfirmedAmount auction's best confirmed total, if any
     */
    private static void requireVisibleAmount(AuctionEntity auction, BigDecimal requestedAmount,
                                             BigDecimal ownConfirmedAmount, BigDecimal bestConfirmedAmount) {
        requireBaseForFirstBid(auction, requestedAmount, ownConfirmedAmount);
        if (ownConfirmedAmount != null && requestedAmount.compareTo(ownConfirmedAmount) <= 0) {
            reject(HttpStatus.CONFLICT, MarketErrorCode.MARKET_AUCTION_BID_NOT_ABOVE_OWN,
                    params(AMOUNT_PARAM, requestedAmount, OWN_CONFIRMED_PARAM, ownConfirmedAmount),
                    "La nueva oferta debe superar tu oferta confirmada.");
        }
        if (bestConfirmedAmount == null) {
            return;
        }
        if (requestedAmount.compareTo(bestConfirmedAmount) <= 0) {
            reject(HttpStatus.CONFLICT, MarketErrorCode.MARKET_AUCTION_BID_NOT_ABOVE_BEST,
                    params(AMOUNT_PARAM, requestedAmount, "bestConfirmedAmount", bestConfirmedAmount),
                    "La oferta debe superar la mejor oferta confirmada.");
        }
        BigDecimal minimum = bestConfirmedAmount.add(incrementOrZero(auction));
        if (requestedAmount.compareTo(minimum) < 0) {
            reject(HttpStatus.CONFLICT, MarketErrorCode.MARKET_AUCTION_BID_INCREMENT_NOT_MET,
                    params(AMOUNT_PARAM, requestedAmount, MINIMUM_PARAM, minimum),
                    "La oferta no alcanza el incremento mínimo sobre la mejor oferta confirmada.");
        }
    }

    /**
     * FINAL_BLIND phase (DEC-014 Option B): frozen visible best + increment.
     * Only students whose bid was confirmed on or before the final phase
     * start may participate.
     * @param auction auction whose increment and cutoff are applied
     * @param requestedAmount requested total amount
     * @param ownBid student's confirmed bid, if any
     */
    private void requireFinalBlindAmount(AuctionEntity auction, BigDecimal requestedAmount,
                                         AuctionBidEntity ownBid) {
        LocalDateTime cutoff = AuctionPhasePolicy.finalPhaseStart(auction).orElseThrow(
                () -> new IllegalStateException("A final blind phase requires its start"));
        if (ownBid == null || !confirmedOnOrBefore(ownBid, cutoff)) {
            reject(HttpStatus.CONFLICT, MarketErrorCode.MARKET_AUCTION_BID_FINAL_PHASE_NOT_ALLOWED,
                    params("auctionId", auction.getId()),
                    "Solo podés ofertar en la fase final si ya ofertaste en la fase visible.");
        }
        BigDecimal ownConfirmedAmount = ownBid.getAmount();
        if (requestedAmount.compareTo(ownConfirmedAmount) <= 0) {
            reject(HttpStatus.CONFLICT, MarketErrorCode.MARKET_AUCTION_BID_NOT_ABOVE_OWN,
                    params(AMOUNT_PARAM, requestedAmount, OWN_CONFIRMED_PARAM, ownConfirmedAmount),
                    "La nueva oferta debe superar tu oferta confirmada.");
        }
        // Without audited revisions (e.g. bids confirmed before the revision
        // log existed) the student's own confirmed total is the safe floor.
        BigDecimal frozenBest = revisionRepository
                .findMaxLiveAmountByAuctionIdConfirmedUntil(auction.getId(), cutoff, AuctionBidStatus.confirmed())
                .orElse(ownConfirmedAmount);
        BigDecimal minimum = frozenBest.add(incrementOrZero(auction));
        if (requestedAmount.compareTo(minimum) < 0) {
            reject(HttpStatus.CONFLICT, MarketErrorCode.MARKET_AUCTION_BID_FINAL_PHASE_INCREMENT_NOT_MET,
                    params(AMOUNT_PARAM, requestedAmount, MINIMUM_PARAM, minimum, "frozenBest", frozenBest),
                    "La oferta no alcanza el incremento mínimo sobre la mejor oferta visible congelada.");
        }
    }

    /**
     * Tells whether the bid was first confirmed on or before the cutoff. A
     * bid without audited revisions falls back to its creation time.
     * @param ownBid student's confirmed bid
     * @param cutoff final phase start
     * @return {@code true} when the bid already counted in the visible phase
     */
    private boolean confirmedOnOrBefore(AuctionBidEntity ownBid, LocalDateTime cutoff) {
        LocalDateTime firstConfirmedAt = revisionRepository
                .findFirstByBidIdOrderByRevisionSequenceAsc(ownBid.getId())
                .map(AuctionBidRevisionEntity::getConfirmedAt)
                .orElse(ownBid.getCreatedAt());
        return firstConfirmedAt != null && !firstConfirmedAt.isAfter(cutoff);
    }

    /**
     * BLIND phase: any enrolled student may bid; an improvement is compared
     * only with the student's own confirmed bid, never with other bids.
     * @param auction auction whose base amount is applied
     * @param requestedAmount requested total amount
     * @param ownConfirmedAmount student's confirmed total, if any
     */
    private static void requireBlindAmount(AuctionEntity auction, BigDecimal requestedAmount,
                                           BigDecimal ownConfirmedAmount) {
        requireBaseForFirstBid(auction, requestedAmount, ownConfirmedAmount);
        if (ownConfirmedAmount != null && requestedAmount.compareTo(ownConfirmedAmount) <= 0) {
            reject(HttpStatus.CONFLICT, MarketErrorCode.MARKET_AUCTION_BID_NOT_ABOVE_OWN,
                    params(AMOUNT_PARAM, requestedAmount, OWN_CONFIRMED_PARAM, ownConfirmedAmount),
                    "La nueva oferta debe superar tu oferta confirmada.");
        }
    }

    /**
     * Requires a first bid to reach the configured base amount.
     * @param auction auction whose base amount is applied
     * @param requestedAmount requested total amount
     * @param ownConfirmedAmount student's confirmed total, if any
     */
    private static void requireBaseForFirstBid(AuctionEntity auction, BigDecimal requestedAmount,
                                               BigDecimal ownConfirmedAmount) {
        BigDecimal baseAmount = auction.getBaseAmount() == null ? BigDecimal.ZERO : auction.getBaseAmount();
        if (ownConfirmedAmount == null && requestedAmount.compareTo(baseAmount) < 0) {
            reject(HttpStatus.CONFLICT, MarketErrorCode.MARKET_AUCTION_BID_BELOW_BASE,
                    params(AMOUNT_PARAM, requestedAmount, "baseAmount", baseAmount),
                    "La primera oferta debe alcanzar el monto base de la subasta.");
        }
    }

    /**
     * Resolves the provisional increment: missing means zero, but the separate
     * strict comparison still rejects equality (feature log L6).
     * @param auction auction whose increment is read
     * @return configured increment, or zero when absent
     */
    private static BigDecimal incrementOrZero(AuctionEntity auction) {
        return auction.getMinIncrement() == null ? BigDecimal.ZERO : auction.getMinIncrement();
    }

    /**
     * Creates a null-free ordered parameter map.
     * @param values alternating names and values
     * @return ordered immutable parameters
     */
    private static Map<String, Object> params(Object... values) {
        return AuctionBidAdmissionException.params(values);
    }

    /**
     * Throws one coded rejection while keeping rule branches concise.
     * @param status response status
     * @param code stable error code
     * @param params explanatory values
     * @param message user-facing explanation
     */
    private static void reject(HttpStatus status, MarketErrorCode code, Map<String, Object> params,
                               String message) {
        throw new AuctionBidAdmissionException(status, code, params, message);
    }
}
