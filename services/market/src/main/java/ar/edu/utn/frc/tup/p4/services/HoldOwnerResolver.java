package ar.edu.utn.frc.tup.p4.services;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Resolves an Accounting-issued {@code holdId} to the Market entity that holds
 * it (US-9472 T05; DEC-029 D21). Used for the hold events Accounting sends
 * with no {@code correlationId}: {@code HOLD_EXPIRED} and the
 * {@code HOLD_RELEASED} of an account deactivation. One resolver serves every
 * kind of hold owner, so auction bids only add a {@link HoldOwner} record.
 */
@SuppressWarnings("PMD.AvoidDuplicateLiterals") // each owner record repeats the same null check message
public interface HoldOwnerResolver {

    /**
     * The entity holding a hold. Sealed, so that a new kind of owner fails to
     * compile until every dispatch over owners handles it.
     */
    sealed interface HoldOwner permits HoldOwner.Order, HoldOwner.GoalContribution, HoldOwner.AuctionBid {

        /**
         * Organization of the row that holds the hold.
         *
         * @return the organization of the owner
         */
        UUID organizationId();

        /**
         * A purchase order holding the hold.
         *
         * @param orderId the order identifier
         * @param organizationId organization of the order
         */
        record Order(Long orderId, UUID organizationId) implements HoldOwner {

            /**
             * Validates the owner: the order identifier is required.
             *
             * @throws NullPointerException when {@code orderId} or {@code
             *     organizationId} is null
             */
            public Order {
                Objects.requireNonNull(orderId, "orderId must not be null");
                Objects.requireNonNull(organizationId, "organizationId must not be null");
            }
        }

        /**
         * A collective goal contribution holding the hold.
         *
         * @param contributionId the goal contribution identifier
         * @param organizationId organization of the contribution
         */
        record GoalContribution(Long contributionId, UUID organizationId) implements HoldOwner {

            /**
             * Validates the owner: the contribution identifier is required.
             *
             * @throws NullPointerException when {@code contributionId} or
             *     {@code organizationId} is null
             */
            public GoalContribution {
                Objects.requireNonNull(contributionId, "contributionId must not be null");
                Objects.requireNonNull(organizationId, "organizationId must not be null");
            }
        }

        /**
         * An auction bid holding the hold (US-11436 T04, DEC-038).
         *
         * @param bidId the auction bid identifier
         * @param organizationId organization of the bid
         */
        record AuctionBid(Long bidId, UUID organizationId) implements HoldOwner {

            /**
             * Validates the owner: the bid identifier is required.
             *
             * @throws NullPointerException when {@code bidId} or {@code
             *     organizationId} is null
             */
            public AuctionBid {
                Objects.requireNonNull(bidId, "bidId must not be null");
                Objects.requireNonNull(organizationId, "organizationId must not be null");
            }
        }
    }

    /**
     * Resolves {@code holdId} to its owner, looking up orders, goal
     * contributions and auction bids. Changes no state.
     *
     * @param holdId the wire {@code holdId}
     * @return the owner, or empty for a {@code null}/blank or unknown
     *     {@code holdId}
     * @throws ar.edu.utn.frc.tup.p4.exceptions.MalformedEventException when
     *     more than one row holds the {@code holdId}
     */
    Optional<HoldOwner> resolve(String holdId);
}
