package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.springframework.data.domain.Persistable;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The winning bid of an auction, resolved once with its evidence (US #8397,
 * Task #12132). The auction id is the primary key, so an auction has a single
 * resolution and a retried or concurrent evaluation reads it instead of
 * drawing again. Every column but the settlement registration moment is
 * immutable after the insert.
 *
 * <p>The evidence is the ordered list of candidates (ascending bid id), the
 * rule applied and the drawn value: the zero-based position of the winner in
 * that list, stored in {@code auction_winner_candidates} whose foreign key
 * keeps every candidate a bid of the same auction. A single top bid wins
 * without draw: rule {@value #SINGLE_TOP_BID_RULE}, drawn value null.</p>
 *
 * <p>It implements {@link Persistable} so saving a new resolution always
 * inserts: a concurrent resolution then fails on the primary key instead of
 * being merged over the stored one.</p>
 */
@Entity
@Table(name = "auction_winner_resolutions")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AuctionWinnerResolutionEntity implements Persistable<UUID> {

    /** Rule recorded when a single bid holds the top amount and nothing is drawn. */
    public static final String SINGLE_TOP_BID_RULE = "SINGLE_TOP_BID";

    /** Maximum length of the rule name column. */
    public static final int RULE_LENGTH = 40;

    /** Coin precision shared with the auction amounts. */
    private static final int AMOUNT_PRECISION = 19;

    /** Whole coins use the existing two-decimal money scale. */
    private static final int AMOUNT_SCALE = 2;

    /** Resolved auction; one resolution per auction. */
    @Id
    @Column(name = "auction_id", nullable = false, updatable = false)
    private UUID auctionId;

    /** Organization inherited from the resolved auction. */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Winning bid, always a bid of the same auction. */
    @Column(name = "winning_bid_id", nullable = false, updatable = false)
    private Long winningBidId;

    /** Top amount the candidates hold. */
    @Column(name = "top_amount", nullable = false, updatable = false,
            precision = AMOUNT_PRECISION, scale = AMOUNT_SCALE)
    private BigDecimal topAmount;

    /** Candidate bid ids in ascending order; the position is the face. */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "auction_winner_candidates",
            joinColumns = {@JoinColumn(name = "auction_id", referencedColumnName = "auction_id"),
                    @JoinColumn(name = "organization_id", referencedColumnName = "organization_id")})
    @OrderColumn(name = "position")
    @Column(name = "bid_id", nullable = false)
    @Getter(AccessLevel.NONE)
    private List<Long> candidateBidIds = new ArrayList<>();

    /** Number of candidates, the faces of the die. */
    @Column(name = "candidate_count", nullable = false, updatable = false)
    private int candidateCount;

    /** Rule that produced the winner. */
    @Column(name = "rule", nullable = false, updatable = false, length = RULE_LENGTH)
    private String rule;

    /** Zero-based position of the winner; {@code null} without draw. */
    @Column(name = "drawn_value", updatable = false)
    private Integer drawnValue;

    /** Moment of the resolution, in the application clock. */
    @Column(name = "resolved_at", nullable = false, updatable = false)
    private LocalDateTime resolvedAt;

    /**
     * Moment the whole settlement step set was registered; {@code null}
     * until then. It is the marker the closing guard requires.
     */
    @Column(name = "settlement_registered_at")
    private LocalDateTime settlementRegisteredAt;

    /** Whether the row is already stored; it decides insert versus merge. */
    @Transient
    @Getter(AccessLevel.NONE)
    private boolean stored;

    /**
     * Records a winner without draw: a single bid holds the top amount.
     * @param organizationId organization of the auction
     * @param auctionId resolved auction
     * @param winningBidId the single top bid
     * @param topAmount its amount
     * @param resolvedAt moment of the resolution
     * @return new resolution with rule {@value #SINGLE_TOP_BID_RULE}
     */
    public static AuctionWinnerResolutionEntity direct(UUID organizationId, UUID auctionId, Long winningBidId,
            BigDecimal topAmount,
            LocalDateTime resolvedAt) {
        require(winningBidId != null, "A resolution requires its winning bid");
        return create(organizationId, auctionId, List.of(winningBidId), topAmount, SINGLE_TOP_BID_RULE, null,
                resolvedAt);
    }

    /**
     * Records a winner drawn among tied bids.
     * @param organizationId organization of the auction
     * @param auctionId resolved auction
     * @param orderedCandidates two or more distinct tied bid ids, ascending
     * @param topAmount the tied amount
     * @param rule name of the rule that drew
     * @param drawnValue zero-based position of the winner in {@code
     *     orderedCandidates}
     * @param resolvedAt moment of the draw
     * @return new resolution whose winner is the candidate at {@code
     *     drawnValue}
     */
    public static AuctionWinnerResolutionEntity drawn(UUID organizationId, UUID auctionId, List<Long> orderedCandidates,
            BigDecimal topAmount, String rule, int drawnValue, LocalDateTime resolvedAt) {
        require(orderedCandidates != null && orderedCandidates.size() > 1, "A draw needs at least two tied bids");
        for (int i = 1; i < orderedCandidates.size(); i++) {
            require(orderedCandidates.get(i - 1) < orderedCandidates.get(i),
                    "Tied bids must be distinct and in ascending id order");
        }
        require(drawnValue >= 0 && drawnValue < orderedCandidates.size(), "The drawn value must name a tied bid");
        return create(organizationId, auctionId, orderedCandidates, topAmount, rule, drawnValue, resolvedAt);
    }

    /**
     * Candidate bid ids in the order the draw used.
     * @return ascending candidate bid ids, unmodifiable
     */
    public List<Long> getCandidateBidIds() {
        return List.copyOf(candidateBidIds);
    }

    /**
     * Records that the full settlement step set is registered.
     * @param now registration moment
     * @throws IllegalStateException when it was already recorded
     */
    public void markSettlementRegistered(LocalDateTime now) {
        require(now != null, "The settlement registration requires its moment");
        if (settlementRegisteredAt != null) {
            throw new IllegalStateException("The settlement of the auction is already registered");
        }
        settlementRegisteredAt = now;
    }

    /**
     * Whether the full settlement step set is registered.
     * @return {@code true} once {@link #markSettlementRegistered} ran
     */
    public boolean isSettlementRegistered() {
        return settlementRegisteredAt != null;
    }

    /**
     * The auction id identifies the resolution.
     * @return resolved auction id
     */
    @Override
    public UUID getId() {
        return auctionId;
    }

    /**
     * A resolution not stored yet is always inserted, never merged.
     * @return {@code true} until the row is persisted or loaded
     */
    @Override
    public boolean isNew() {
        return !stored;
    }

    /** Marks the resolution as stored once it is inserted or loaded. */
    @PostPersist
    @PostLoad
    protected void markStored() {
        stored = true;
    }

    /**
     * Builds a validated resolution.
     * @param organizationId organization of the auction
     * @param auctionId resolved auction
     * @param candidates ascending candidate bid ids
     * @param topAmount top amount
     * @param rule rule name
     * @param drawnValue drawn position or {@code null}
     * @param resolvedAt resolution moment
     * @return the resolution
     */
    private static AuctionWinnerResolutionEntity create(UUID organizationId, UUID auctionId,
            List<Long> candidates, BigDecimal topAmount,
            String rule, Integer drawnValue, LocalDateTime resolvedAt) {
        require(organizationId != null, "A resolution requires its organization");
        require(auctionId != null, "A resolution requires its auction");
        require(topAmount != null && topAmount.signum() > 0, "The top amount must be positive");
        require(rule != null && !rule.isBlank() && rule.length() <= RULE_LENGTH, "A resolution requires its rule");
        require(resolvedAt != null, "A resolution requires its moment");
        AuctionWinnerResolutionEntity resolution = new AuctionWinnerResolutionEntity();
        resolution.auctionId = auctionId;
        resolution.organizationId = organizationId;
        resolution.candidateBidIds = new ArrayList<>(candidates);
        resolution.candidateCount = candidates.size();
        resolution.winningBidId = drawnValue == null ? candidates.getFirst() : candidates.get(drawnValue);
        resolution.topAmount = topAmount;
        resolution.rule = rule;
        resolution.drawnValue = drawnValue;
        resolution.resolvedAt = resolvedAt;
        return resolution;
    }

    /**
     * Fails with an {@link IllegalArgumentException} when the condition does
     *     not hold.
     * @param condition condition to check
     * @param message failure message
     */
    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalArgumentException(message);
        }
    }
}
