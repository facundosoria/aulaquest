package ar.edu.utn.frc.tup.p4.services;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Resolves the {@code sourceReferenceId} of an Accounting {@code ITEM_CREDITED}
 * to the Market entity the item was credited for (US-9472 T04; DEC-029 D19):
 * a purchase order, a contribution to a collective goal, or the winning bid of
 * an auction (US #8397, Task #8418). Every contributor of a goal shares its
 * {@code goalRef} as the reference, so a contribution is identified by the
 * reference plus the event's {@code studentId}; likewise every bidder of an
 * auction shares the auction id, and only the winner's student resolves.
 */
public interface ItemCreditOwnerResolver {

    /**
     * The entity an item was credited for. Sealed, so that every dispatch
     * over owners handles every kind.
     */
    sealed interface ItemCreditOwner
            permits ItemCreditOwner.Order, ItemCreditOwner.GoalContribution, ItemCreditOwner.AuctionWinner {

        /**
         * Organization of the row the item was credited for.
         *
         * @return the organization of the owner
         */
        UUID organizationId();

        /**
         * A purchase order the item was credited for.
         *
         * @param orderId the order identifier
         * @param organizationId organization of the order
         */
        record Order(Long orderId, UUID organizationId) implements ItemCreditOwner {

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
         * A collective goal contribution the item was credited for.
         *
         * @param contributionId the goal contribution identifier
         * @param organizationId organization of the contribution
         */
        record GoalContribution(Long contributionId, UUID organizationId) implements ItemCreditOwner {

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
         * The winning bid of an auction the item was credited for.
         *
         * @param auctionId the auction identifier, shared by all its bidders
         * @param bidId the winning bid identifier
         * @param organizationId organization of the auction
         */
        record AuctionWinner(UUID auctionId, Long bidId, UUID organizationId) implements ItemCreditOwner {

            /**
             * Validates the owner: the auction and the winning bid are required.
             *
             * @throws NullPointerException when {@code auctionId}, {@code bidId} or
             *     {@code organizationId} is null
             */
            public AuctionWinner {
                Objects.requireNonNull(auctionId, "auctionId must not be null");
                Objects.requireNonNull(bidId, "bidId must not be null");
                Objects.requireNonNull(organizationId, "organizationId must not be null");
            }
        }
    }

    /**
     * Resolves the owner, looking up active orders first (by {@code orderRef},
     * or by numeric id), then the student's goal contribution (by
     * {@code goalRef}) and finally the auction the student won (by auction
     * id). Changes no state.
     *
     * @param sourceReferenceId the wire {@code sourceReferenceId}
     * @param studentId the wire {@code studentId} of the credited item
     * @return the owner, or empty for a missing, malformed or unknown
     *     reference
     */
    Optional<ItemCreditOwner> resolve(String sourceReferenceId, String studentId);
}
