package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.AiCreditOrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditDeliveryStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditRefundStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditReservationStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditSourceType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Repository interface for managing AI credit orders.
 */
@Repository
public interface AiCreditOrderRepository extends JpaRepository<AiCreditOrderEntity, Long> {

    /**
     * Finds an AI credit order by its unique LLM order identifier.
     *
     * @param llmOrderId unique LLM order identifier
     * @return optional containing the order if found
     */
    Optional<AiCreditOrderEntity> findByLlmOrderId(UUID llmOrderId);

    /**
     * Finds an AI credit order by organization and LLM order identifier.
     *
     * @param organizationId owning organization identifier
     * @param llmOrderId unique LLM order identifier
     * @return optional containing the order if found
     */
    Optional<AiCreditOrderEntity> findByOrganizationIdAndLlmOrderId(UUID organizationId, UUID llmOrderId);

    /**
     * Finds an AI credit order by organization, source type, and source identifier.
     *
     * @param organizationId owning organization identifier
     * @param sourceType source type (ORDER, AUCTION)
     * @param sourceId source record identifier
     * @return optional containing the order if found
     */
    Optional<AiCreditOrderEntity> findByOrganizationIdAndSourceTypeAndSourceId(
            UUID organizationId, AiCreditSourceType sourceType, String sourceId);

    /**
     * Finds pending or failed AI credit orders scheduled for retry
     * at or before the given threshold.
     *
     * @param deliveryStatus target delivery status
     * @param nextAttemptAt threshold timestamp for retry
     * @return list of orders eligible for retry
     */
    List<AiCreditOrderEntity> findByDeliveryStatusAndNextAttemptAtLessThanEqual(
            AiCreditDeliveryStatus deliveryStatus, LocalDateTime nextAttemptAt);

    /**
     * Finds pending AI credit order cancellations scheduled for retry
     * at or before the given threshold.
     *
     * @param reservationStatus target reservation status (RESERVED)
     * @param deliveryStatus target delivery status (NOT_REQUESTED)
     * @param nextAttemptAt threshold timestamp for retry
     * @return list of orders eligible for cancellation retry
     */
    List<AiCreditOrderEntity> findByReservationStatusAndDeliveryStatusAndNextAttemptAtLessThanEqual(
            AiCreditReservationStatus reservationStatus,
            AiCreditDeliveryStatus deliveryStatus,
            LocalDateTime nextAttemptAt);

    /**
     * Finds the order whose last refund request carried this {@code event_id}
     * (the {@code correlation_id} of Accounting's answer).
     *
     * @param refundEventId event id of {@code PURCHASE_REFUND_REQUESTED}
     * @return the order, when known
     */
    Optional<AiCreditOrderEntity> findByRefundEventId(UUID refundEventId);

    /**
     * Finds a charged order by the hold Accounting answered about, used when
     * an answer's correlation is unknown.
     *
     * @param holdOrderId Accounting {@code order_id} of the hold
     * @param holdId Accounting hold id
     * @return the order, when known
     */
    Optional<AiCreditOrderEntity> findFirstByHoldOrderIdAndHoldId(String holdOrderId, String holdId);

    /**
     * Lists refund requests still unanswered since the given moment, for
     * the job to send again.
     *
     * @param refundStatus refund state, {@code REQUESTED}
     * @param requestedBefore inclusive limit of the last send
     * @return the unanswered orders
     */
    List<AiCreditOrderEntity> findByRefundStatusAndRefundRequestedAtLessThanEqual(
            AiCreditRefundStatus refundStatus, LocalDateTime requestedBefore);

    /**
     * Finds orders matching the given refund status whose reservation status
     * is not the excluded one (e.g. {@code CLOSURE_REQUIRED} excluding
     * {@code RECONCILIATION_REQUIRED}).
     *
     * @param refundStatus target refund status
     * @param reservationStatus excluded reservation status
     * @return list of orders eligible for closure
     */
    List<AiCreditOrderEntity> findByRefundStatusAndReservationStatusNot(
            AiCreditRefundStatus refundStatus, AiCreditReservationStatus reservationStatus);
}
