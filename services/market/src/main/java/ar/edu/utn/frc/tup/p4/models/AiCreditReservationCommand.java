package ar.edu.utn.frc.tup.p4.models;

import ar.edu.utn.frc.tup.p4.models.enums.AiCreditSourceType;

import java.util.UUID;

/**
 * Command to reserve AI credits for a purchase order or auction winner
 * (contract {@code b8-candidate-1} §4.3).
 *
 * @param organizationId tenant organization identifier
 * @param courseId course cohort identifier
 * @param studentId student user identifier
 * @param llmOrderId unique LLM order identifier (order_ref or auction id)
 * @param sourceType source of reservation (ORDER or AUCTION)
 * @param sourceId identifier of the source entity
 * @param offerRef offer reference, a decimal id ({@code "42"})
 * @param capacityPoolId opaque capacity pool identifier
 * @param creditsQuantity quantity of credits in package
 */
public record AiCreditReservationCommand(
        UUID organizationId,
        String courseId,
        String studentId,
        UUID llmOrderId,
        AiCreditSourceType sourceType,
        String sourceId,
        String offerRef,
        UUID capacityPoolId,
        int creditsQuantity
) {
}
