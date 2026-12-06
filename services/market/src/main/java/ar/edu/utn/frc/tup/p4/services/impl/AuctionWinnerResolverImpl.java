package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionWinnerResolutionEntity;
import ar.edu.utn.frc.tup.p4.models.AuctionBidCandidate;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionWinnerResolutionRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionTieBreakRule;
import ar.edu.utn.frc.tup.p4.services.AuctionWinnerResolver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Winner resolution stored once per auction (US #8397, Task #12132).
 *
 * <p>It joins the caller's transaction, so the resolution commits or rolls
 * back with the caller's work and never waits on locks the caller holds.
 * The draw happens before the insert, and the insert is idempotent
 * ({@code ON CONFLICT DO NOTHING}): an evaluation that loses a race inserts
 * nothing, discards its own draw and returns the stored resolution. The
 * persisted draw is therefore the only authoritative evidence of the
 * tie-break; a discarded draw is never shown nor stored.</p>
 *
 * <p>The resolution moment is truncated to microseconds, the precision of
 * the column, so the returned resolution equals the stored one.</p>
 */
@Service
public class AuctionWinnerResolverImpl implements AuctionWinnerResolver {

    /** Logger instance. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AuctionWinnerResolverImpl.class);

    /** Number of top bids that wins without a draw. */
    private static final int SINGLE = 1;

    /** Stored resolutions, one per auction. */
    private final AuctionWinnerResolutionRepository resolutions;

    /** Tie-break rule in force. */
    private final AuctionTieBreakRule tieBreakRule;

    /** Persisted bids, to check every candidate. */
    private final AuctionBidRepository bids;

    /** Application clock for the resolution moment. */
    private final Clock clock;

    /**
     * Creates the resolver.
     * @param repository stored resolutions
     * @param rule tie-break rule in force
     * @param bidRepository persisted bids
     * @param applicationClock application clock
     */
    public AuctionWinnerResolverImpl(AuctionWinnerResolutionRepository repository, AuctionTieBreakRule rule,
            AuctionBidRepository bidRepository, Clock applicationClock) {
        this.resolutions = repository;
        this.tieBreakRule = rule;
        this.bids = bidRepository;
        this.clock = applicationClock;
    }

    /**
     * Returns the stored resolution of the auction or resolves it now.
     * @param organizationId organization of the auction
     * @param auctionId auction to resolve
     * @param confirmedBids confirmed bids of the auction, with distinct ids
     * @return the single resolution of the auction
     */
    @Override
    @Transactional
    public AuctionWinnerResolutionEntity resolve(UUID organizationId, UUID auctionId,
            Collection<AuctionBidCandidate> confirmedBids) {
        java.util.Objects.requireNonNull(organizationId, "The auction organization is required");
        validate(auctionId, confirmedBids);
        Optional<AuctionWinnerResolutionEntity> stored =
                resolutions.findByOrganizationIdAndAuctionId(organizationId, auctionId);
        if (stored.isPresent()) {
            return stored.get();
        }
        requirePersistedBidsOf(organizationId, auctionId, confirmedBids);
        AuctionWinnerResolutionEntity resolution = draw(organizationId, auctionId, confirmedBids);
        if (!resolutions.insertIfAbsent(resolution)) {
            LOGGER.info("Auction winner already resolved by a concurrent evaluation: auctionId={}", auctionId);
        }
        return resolutions.findByOrganizationIdAndAuctionId(organizationId, auctionId)
                .orElseThrow(() -> new IllegalStateException("The auction resolution could not be read back"));
    }

    /**
     * Reads the stored resolution without resolving.
     * @param organizationId organization of the auction
     * @param auctionId auction identifier
     * @return the resolution, or empty when the auction is not resolved yet
     */
    @Override
    @Transactional(readOnly = true)
    public Optional<AuctionWinnerResolutionEntity> find(UUID organizationId, UUID auctionId) {
        return resolutions.findByOrganizationIdAndAuctionId(organizationId, auctionId);
    }

    /**
     * Picks the winner among the bids at the top amount.
     * @param organizationId organization of the auction
     * @param auctionId auction to resolve
     * @param confirmedBids validated confirmed bids
     * @return the new, not yet stored, resolution
     */
    private AuctionWinnerResolutionEntity draw(UUID organizationId, UUID auctionId,
            Collection<AuctionBidCandidate> confirmedBids) {
        BigDecimal top = confirmedBids.stream().map(AuctionBidCandidate::amount)
                .max(Comparator.naturalOrder()).orElseThrow();
        List<AuctionBidCandidate> tied = confirmedBids.stream()
                .filter(bid -> bid.amount().compareTo(top) == 0)
                .sorted(Comparator.comparing(AuctionBidCandidate::bidId))
                .toList();
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        if (tied.size() == SINGLE) {
            return AuctionWinnerResolutionEntity.direct(organizationId, auctionId, tied.getFirst().bidId(), top, now);
        }
        int drawnValue = tieBreakRule.draw(tied);
        List<Long> candidates = tied.stream().map(AuctionBidCandidate::bidId).toList();
        return AuctionWinnerResolutionEntity.drawn(organizationId, auctionId, candidates, top,
                tieBreakRule.name(), drawnValue, now);
    }

    /**
     * Rejects candidates that are not stored bids of the auction with the
     * stored amount, before any draw: a foreign or forged candidate could
     * otherwise enter the evidence even when it loses.
     * @param organizationId organization of the auction
     * @param auctionId auction to resolve
     * @param candidates candidate bids
     */
    private void requirePersistedBidsOf(UUID organizationId, UUID auctionId,
            Collection<AuctionBidCandidate> candidates) {
        Map<Long, AuctionBidEntity> stored = bids.findByOrganizationIdAndIdIn(organizationId,
                        candidates.stream().map(AuctionBidCandidate::bidId).toList()).stream()
                .collect(Collectors.toMap(AuctionBidEntity::getId, Function.identity()));
        for (AuctionBidCandidate candidate : candidates) {
            AuctionBidEntity bid = stored.get(candidate.bidId());
            if (bid == null || !organizationId.equals(bid.getOrganizationId())
                    || !auctionId.equals(bid.getAuctionId())) {
                throw new IllegalArgumentException("Every candidate must be a stored bid of the auction");
            }
            if (bid.getAmount().compareTo(candidate.amount()) != 0) {
                throw new IllegalArgumentException("A candidate amount must match its stored bid");
            }
        }
    }

    /**
     * Rejects a request that cannot be resolved.
     * @param auctionId auction to resolve
     * @param confirmedBids candidate bids
     */
    private static void validate(UUID auctionId, Collection<AuctionBidCandidate> confirmedBids) {
        if (auctionId == null) {
            throw new IllegalArgumentException("A winner resolution requires its auction");
        }
        if (confirmedBids == null || confirmedBids.isEmpty()) {
            throw new IllegalArgumentException("A winner resolution requires at least one confirmed bid");
        }
        long distinct = confirmedBids.stream().map(AuctionBidCandidate::bidId).distinct().count();
        if (distinct != confirmedBids.size()) {
            throw new IllegalArgumentException("A winner resolution cannot repeat a bid");
        }
    }
}
