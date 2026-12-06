package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A {@code HOLD_RELEASED} seen for the hold of an auction bid (US #8397, Task
 * #8419), persisted whether or not the bid's {@code LOSER_RELEASE} step
 * exists yet. Accounting can release a hold on its own (account deactivation,
 * expiry) before the settlement is registered; without this record that
 * answer would be deduplicated and lost, and the dispatcher would later send
 * a second release for a hold that is already gone. The hold id is the key,
 * so the first observation of a hold is the one kept.
 *
 * <p>A {@code HOLD_EXPIRED} is recorded the same way, with
 * {@link #EXPIRED_REASON} as its reason so it stays distinguishable from a
 * release. For a losing bid the expiry counts as the hold being released;
 * what an expired winner hold means is a separate decision and no winner
 * step reads this table.</p>
 *
 * <p>It never changes a bid: bid statuses belong to the bidding task
 * (#8412).</p>
 */
@Entity
@Table(name = "auction_hold_release_observations")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AuctionHoldReleaseObservationEntity {

    /** Reason stored for a {@code HOLD_EXPIRED} observation. */
    public static final String EXPIRED_REASON = "HOLD_EXPIRED";

    /** Length of the hold id, as in the bids. */
    private static final int HOLD_ID_LENGTH = 100;

    /** Length of the stored reason. */
    private static final int REASON_LENGTH = 100;

    /** Released hold. */
    @Id
    @Column(name = "hold_id", nullable = false, length = HOLD_ID_LENGTH)
    private String holdId;

    /** Organization of the bid; the observation is read and written only inside it. */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Bid that held it. */
    @Column(name = "bid_id", nullable = false)
    private Long bidId;

    /** Event id of the {@code HOLD_RELEASED} answer. */
    @Column(name = "event_id", nullable = false)
    private UUID eventId;

    /** Release reason carried by the answer, when it had one. */
    @Column(name = "reason", length = REASON_LENGTH)
    private String reason;

    /** Moment the release was observed. */
    @Column(name = "observed_at", nullable = false)
    private LocalDateTime observedAt;

    /**
     * Records the observation of a released hold.
     * @param organizationId organization of the bid
     * @param holdId released hold
     * @param bidId bid that held it
     * @param eventId event id of the answer
     * @param reason release reason, or {@code null}
     * @param now observation moment
     * @return the observation
     */
    public static AuctionHoldReleaseObservationEntity observe(UUID organizationId, String holdId, Long bidId,
            UUID eventId, String reason, LocalDateTime now) {
        if (organizationId == null) {
            throw new IllegalArgumentException("A hold release observation requires its organization");
        }
        AuctionHoldReleaseObservationEntity observation = new AuctionHoldReleaseObservationEntity();
        observation.organizationId = organizationId;
        observation.holdId = holdId;
        observation.bidId = bidId;
        observation.eventId = eventId;
        observation.reason = reason == null || reason.length() <= REASON_LENGTH
                ? reason : reason.substring(0, REASON_LENGTH);
        observation.observedAt = now;
        return observation;
    }
}
