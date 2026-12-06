package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.exceptions.AuctionBidAdmissionException;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Lifetime of the {@code AUCTION_BID} holds (US #8397, decision D2). Accounting
 * requires a positive {@code ttl_seconds} for them, and a hold must outlive the
 * auction, its winner evaluation and the settlement. Every hold is therefore
 * requested until the auction ends plus a configurable margin
 * ({@code market.auctions.bid-hold.ttl-margin}, default 24 hours), and the
 * winner's hold is extended by the same margin when the settlement starts.
 * When the required lifetime exceeds {@code market.auctions.hold-max-ttl}, the
 * bid is rejected fail-fast without requesting a hold.
 */
@Component
public class AuctionHoldTtlPolicy {

    /** Logger instance. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AuctionHoldTtlPolicy.class);

    /** Message for a professor whose auction duration needs a hold longer than allowed. */
    static final String DURATION_EXCEEDS_HOLD_MAX_MESSAGE = "La duración de la subasta más %d horas de margen "
            + "de reserva no puede superar %d horas, el máximo de reserva de monedas permitido.";

    /** Time a hold is kept beyond the end of its auction. */
    private final Duration margin;

    /** Maximum hold TTL allowed by Accounting. */
    private final Duration maxTtl;

    /**
     * Creates the policy with both margin and max TTL.
     * @param configuredMargin time a hold is kept beyond the end of its auction
     * @param configuredMaxTtl maximum hold TTL allowed
     * @throws IllegalStateException when margin or maxTtl is missing
     *         or not positive
     */
    public AuctionHoldTtlPolicy(@Value("${market.auctions.bid-hold.ttl-margin:PT24H}") Duration configuredMargin,
                                @Value("${market.auctions.hold-max-ttl:P16D}") Duration configuredMaxTtl) {
        if (configuredMargin == null || configuredMargin.isZero() || configuredMargin.isNegative()) {
            throw new IllegalStateException("market.auctions.bid-hold.ttl-margin must be positive, got "
                    + configuredMargin);
        }
        if (configuredMaxTtl == null || configuredMaxTtl.isZero() || configuredMaxTtl.isNegative()) {
            throw new IllegalStateException("market.auctions.hold-max-ttl must be positive, got "
                    + configuredMaxTtl);
        }
        this.margin = configuredMargin;
        this.maxTtl = configuredMaxTtl;
    }

    /**
     * Computes the lifetime of a hold requested now for an auction, rejecting
     * when exceeding maxTtl.
     * @param auctionId id of the auction for warning logs if rejected
     * @param endsAt moment the auction ends
     * @param now moment the hold is requested
     * @return seconds from now to the end of the auction plus the margin;
     *         always positive
     * @throws IllegalStateException when that lifetime is not positive
     * @throws AuctionBidAdmissionException when the required lifetime
     *         exceeds maxTtl
     */
    public long ttlSeconds(UUID auctionId, LocalDateTime endsAt, LocalDateTime now) {
        Objects.requireNonNull(endsAt, "endsAt must not be null");
        Objects.requireNonNull(now, "now must not be null");
        long seconds = HoldTtl.seconds(now, endsAt, margin);
        if (seconds <= 0) {
            throw new IllegalStateException("The hold lifetime is not positive: endsAt=" + endsAt + ", now=" + now);
        }
        if (HoldTtl.exceeds(seconds, maxTtl)) {
            LOGGER.warn("Auction hold TTL exceeds maximum: auctionId={}, rawSeconds={}, maxSeconds={}",
                    auctionId, seconds, maxTtl.toSeconds());
            throw new AuctionBidAdmissionException(
                    HttpStatus.CONFLICT,
                    MarketErrorCode.MARKET_HOLD_REJECTED,
                    Map.of("holdReason", "INVALID_TTL"),
                    OrderRejectionMessageServiceImpl.INVALID_TTL_MESSAGE
            );
        }
        return seconds;
    }

    /**
     * Tells whether an auction of this duration needs a hold longer than the
     * maximum. Bids only exist once the auction is open, and it ends its full
     * duration after opening, so the longest hold any bid needs is the
     * duration plus the margin, whenever the auction starts.
     * @param durationMinutes auction duration
     * @return {@code true} when the duration plus the margin exceeds the maximum
     */
    public boolean exceedsMax(int durationMinutes) {
        return HoldTtl.exceeds(Duration.ofMinutes(durationMinutes).plus(margin).toSeconds(), maxTtl);
    }

    /**
     * Rejects an auction whose duration needs a hold longer than the maximum,
     * telling the professor how long it may last.
     * @param durationMinutes auction duration, ignored when {@code null}
     * @param fieldName wire field name to report in the validation error
     * @throws InvalidRequestException when the duration plus the margin
     *         exceeds the maximum
     */
    public void requireDurationWithinMax(Integer durationMinutes, String fieldName) {
        if (durationMinutes == null || !exceedsMax(durationMinutes)) {
            return;
        }
        throw new InvalidRequestException(fieldName,
                String.format(DURATION_EXCEEDS_HOLD_MAX_MESSAGE, margin.toHours(), maxTtl.toHours()),
                MarketErrorCode.VALIDATION_OUT_OF_RANGE,
                Map.of("max", maxTtl.toString(), "margin", margin.toString()));
    }

    /**
     * Computes the new expiry of the winner's hold when the settlement starts.
     * @param now local moment the settlement starts
     * @param zone application clock zone, used to recover the actual instant
     * @return that instant plus the margin
     */
    public Instant expiryFrom(LocalDateTime now, ZoneId zone) {
        Objects.requireNonNull(now, "now must not be null");
        return now.atZone(Objects.requireNonNull(zone, "zone must not be null")).toInstant().plus(margin);
    }

    /**
     * Decides the expiry extension of the winner's hold when the settlement
     * starts: {@code max(now, endsAt) + margin}. A hold is requested until
     * the scheduled end plus the margin, so when that end is still ahead (an
     * early manual close) the hold already outlives {@code now + margin} and
     * extending it would only try to shorten it, which Accounting rejects.
     * @param endsAt scheduled end of the auction, {@code null} when unknown
     * @param now local moment the settlement starts
     * @param zone application clock zone, used to recover the actual instant
     * @return the new expiry, or empty when the extension must not be sent
     */
    public Optional<Instant> settlementExtension(LocalDateTime endsAt, LocalDateTime now, ZoneId zone) {
        Objects.requireNonNull(now, "now must not be null");
        if (endsAt != null && endsAt.isAfter(now)) {
            return Optional.empty();
        }
        return Optional.of(expiryFrom(now, zone));
    }
}
