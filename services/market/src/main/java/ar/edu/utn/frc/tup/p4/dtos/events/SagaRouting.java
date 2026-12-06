package ar.edu.utn.frc.tup.p4.dtos.events;

import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;

import java.util.Objects;
import java.util.UUID;

/**
 * Routing context carried by a saga command port call (US-138 T07, design
 * Interfaces; US-9472 T03). It fills the outbox row's {@code aggregate_type},
 * {@code aggregate_id} and {@code message_key}. {@code studentId} is
 * available to a {@code mock}-transport loopback for its sentinel checks,
 * since neither the confirm nor the release payload carries it (D3).
 *
 * <p>An order row may go without a key: the relay keys it by its order's
 * {@code studentId} (KD5). Any other aggregate must carry its own key.</p>
 *
 * @param aggregateType discriminator stored in {@code aggregate_type}
 * @param aggregateId identifier stored in {@code aggregate_id}
 * @param studentId identifier of the student who owns the aggregate
 * @param messageKey Kafka message key, {@code null} only for an order row
 * @param organizationId organization of the aggregate row
 */
public record SagaRouting(String aggregateType, Long aggregateId, String studentId, String messageKey,
                          UUID organizationId) {

    /**
     * Validates the routing: the aggregate type is required, and every
     * aggregate other than an order needs a non-blank message key.
     *
     * @throws NullPointerException when the type or the organization is null
     * @throws IllegalArgumentException when a non-order routing has no key
     */
    public SagaRouting {
        Objects.requireNonNull(aggregateType, "aggregateType must not be null");
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        if (!OutboxEventEntity.AGGREGATE_ORDER.equals(aggregateType)
                && (messageKey == null || messageKey.isBlank())) {
            throw new IllegalArgumentException("messageKey must not be blank for aggregate " + aggregateType);
        }
    }

    /**
     * Routes a command of an order, without its own message key (KD5).
     *
     * @param orderId persisted order identifier
     * @param orderStudentId identifier of the student who owns the order
     * @param orderOrganizationId organization of the order
     */
    public SagaRouting(Long orderId, String orderStudentId, UUID orderOrganizationId) {
        this(OutboxEventEntity.AGGREGATE_ORDER, orderId, orderStudentId, null, orderOrganizationId);
    }

    /**
     * Routes a hold command of one goal contribution (US-9472 T03), keyed by
     * its goal with {@link #collectiveKey} (DEC-029, Q-026 #10), so every
     * command of one goal keeps its order in one partition.
     *
     * @param contributionId persisted goal contribution identifier
     * @param studentId identifier of the contributing student
     * @param courseId course of the goal
     * @param goalOrderId the goal's {@code order_id} for Accounting
     * @param organizationId organization of the contribution, the one of its goal
     * @return the goal contribution routing
     */
    public static SagaRouting goalContribution(Long contributionId, String studentId, String courseId,
            String goalOrderId, UUID organizationId) {
        return new SagaRouting(OutboxEventEntity.AGGREGATE_GOAL_CONTRIBUTION, contributionId, studentId,
                collectiveKey(courseId, goalOrderId), organizationId);
    }

    /**
     * Routes a command of an entire collective goal (US-9475 T03, US-9477 T01),
     * keyed by its goal with {@link #collectiveKey} (DEC-029, Q-026 #10).
     *
     * @param goalId persisted goal identifier
     * @param courseId course of the goal
     * @param goalOrderId the goal's {@code order_id} for Accounting
     * @param organizationId organization of the goal
     * @return the goal routing
     */
    public static SagaRouting goal(Long goalId, String courseId, String goalOrderId, UUID organizationId) {
        return new SagaRouting(OutboxEventEntity.AGGREGATE_GOAL, goalId, null,
                collectiveKey(courseId, goalOrderId), organizationId);
    }

    /**
     * Routes the {@code ITEM_CONFIRMED} of one goal contribution (US-9474
     * T03), keyed by the contributor's {@code studentId} like a direct
     * purchase's item on {@code market.events}. The collective key stays for
     * the goal's commands on {@code accounting.events}.
     *
     * @param contributionId persisted goal contribution identifier
     * @param studentId identifier of the contributing student
     * @param organizationId organization of the contribution, the one of its goal
     * @return the contribution's item routing
     */
    public static SagaRouting goalItem(Long contributionId, String studentId, UUID organizationId) {
        return new SagaRouting(OutboxEventEntity.AGGREGATE_GOAL_CONTRIBUTION, contributionId, studentId, studentId,
                organizationId);
    }

    /**
     * Routes a hold command of one auction bid (US-11436 T02), keyed by the
     * bidder's account with {@link #accountKey} (DEC-038), so every command of
     * one bidder in the course keeps its order in one partition. The aggregate
     * id is the bid's; the auction travels only as the payload's
     * {@code order_id}.
     *
     * @param bidId persisted auction bid identifier
     * @param studentId identifier of the bidder
     * @param courseId course of the auction
     * @param organizationId organization of the bid, the one of its auction
     * @return the auction bid routing
     */
    public static SagaRouting auctionBid(Long bidId, String studentId, String courseId, UUID organizationId) {
        return new SagaRouting(OutboxEventEntity.AGGREGATE_AUCTION_BID, bidId, studentId,
                accountKey(studentId, courseId), organizationId);
    }

    /**
     * Routes the {@code ITEM_CONFIRMED} of an auction's winner (US #8397, Task
     * #8418), keyed by the winner's {@code studentId} like the item of a direct
     * purchase on {@code market.events}. The aggregate id is the winning bid's;
     * the auction travels only as the payload's {@code order_id}.
     *
     * @param bidId persisted winning bid identifier
     * @param studentId identifier of the winner
     * @param organizationId organization of the auction
     * @return the auction item routing
     */
    public static SagaRouting auctionItem(Long bidId, String studentId, UUID organizationId) {
        return new SagaRouting(OutboxEventEntity.AGGREGATE_AUCTION_BID, bidId, studentId, studentId, organizationId);
    }

    /**
     * Builds the key of a message about one student's account in a course,
     * {@code student_id:course_id} (DEC-038, contratos-kafka §4.5), the same
     * {@code AccountingKey} Accounting answers with.
     *
     * @param studentId identifier of the student
     * @param courseId course of the account
     * @return the account message key
     * @throws IllegalArgumentException when either part is null, blank or
     *     longer than {@link ExternalId#MAX_LENGTH}, so the key always fits
     *     {@link OutboxEventEntity#MESSAGE_KEY_LENGTH}
     */
    public static String accountKey(String studentId, String courseId) {
        requireKeyPart("studentId", studentId);
        requireKeyPart("courseId", courseId);
        return studentId + ":" + courseId;
    }

    /**
     * Validates one part of an account key with Accounting's identifier limit.
     *
     * @param field name of the part, for the error message
     * @param value the part to validate
     * @throws IllegalArgumentException when it is null, blank or too long
     */
    private static void requireKeyPart(String field, String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        if (!ExternalId.fits(value)) {
            throw new IllegalArgumentException(field + " must be at most " + ExternalId.MAX_LENGTH + " characters");
        }
    }

    /**
     * Builds the key of a collective message, {@code course_id:order_id}
     * (DEC-029, Q-026 #10).
     *
     * @param courseId course of the goal
     * @param goalOrderId the goal's {@code order_id} ({@code goal_ref})
     * @return the collective message key
     * @throws IllegalArgumentException when either part is null or blank
     */
    public static String collectiveKey(String courseId, String goalOrderId) {
        if (courseId == null || courseId.isBlank() || goalOrderId == null || goalOrderId.isBlank()) {
            throw new IllegalArgumentException("courseId and goalOrderId must not be blank");
        }
        return courseId + ":" + goalOrderId;
    }
}
