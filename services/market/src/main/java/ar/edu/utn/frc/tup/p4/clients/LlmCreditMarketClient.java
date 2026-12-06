package ar.edu.utn.frc.tup.p4.clients;

import ar.edu.utn.frc.tup.p4.dtos.llm.LlmOrderClosureRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmOrderClosureResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmOrderDto;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmPoolDto;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmReserveRequestDto;

import java.util.Optional;
import java.util.UUID;

/**
 * Client for communicating with the external LLM Credit Market service
 * (contract {@code b8-candidate-1}). Plain interface without Spring annotations.
 */
public interface LlmCreditMarketClient {

    /**
     * Links a capacity pool to a market catalog offer.
     *
     * @param organizationId organization identifier
     * @param cohortId course cohort identifier
     * @param offerRef offer reference, a decimal id ({@code "42"})
     * @param creditsQuantity credits package quantity (multiple of 10)
     * @return the linked capacity pool details
     */
    LlmPoolDto linkPool(UUID organizationId, String cohortId, String offerRef, int creditsQuantity);

    /**
     * Queries the current state of a capacity pool.
     *
     * @param organizationId organization identifier
     * @param cohortId course cohort identifier
     * @param capacityPoolId opaque capacity pool identifier
     * @return current capacity pool details
     */
    LlmPoolDto getPool(UUID organizationId, String cohortId, UUID capacityPoolId);

    /**
     * Places a credit reservation for an order or auction winner.
     *
     * @param llmOrderId external order reference
     * @param request reservation parameters
     * @return the order status with reservation details
     */
    LlmOrderDto reserve(UUID llmOrderId, LlmReserveRequestDto request);

    /**
     * Queries the status of an existing credit order.
     *
     * @param organizationId organization identifier
     * @param cohortId course cohort identifier
     * @param llmOrderId external order reference
     * @return the order status, or empty if 404 order_not_found
     */
    Optional<LlmOrderDto> getOrder(UUID organizationId, String cohortId, UUID llmOrderId);

    /**
     * Requests delivery of reserved credits once payment has committed.
     *
     * @param organizationId organization identifier
     * @param cohortId course cohort identifier
     * @param llmOrderId external order reference
     * @param reservationId reservation identifier
     * @param holdId coin hold identifier from Accounting
     * @return the order status after delivery
     */
    LlmOrderDto deliver(UUID organizationId, String cohortId, UUID llmOrderId, UUID reservationId, String holdId);

    /**
     * Requests cancellation of a credit reservation when payment was released.
     *
     * @param organizationId organization identifier
     * @param cohortId course cohort identifier
     * @param llmOrderId external order reference
     * @param reservationId reservation identifier
     * @param holdId coin hold identifier from Accounting, or null if unheld
     * @return the order status after cancellation
     */
    LlmOrderDto cancel(UUID organizationId, String cohortId, UUID llmOrderId, UUID reservationId, String holdId);

    /**
     * Requests closure of a capacity pool.
     *
     * @param organizationId organization identifier
     * @param cohortId course cohort identifier
     * @param capacityPoolId opaque capacity pool identifier
     * @return the pool details after closure request
     */
    LlmPoolDto requestClosure(UUID organizationId, String cohortId, UUID capacityPoolId);

    /**
     * Requests definitive closure of an undelivered credit order in LLM.
     *
     * @param organizationId organization identifier
     * @param llmOrderId external order reference
     * @param request closure parameters
     * @return the order closure response
     */
    LlmOrderClosureResponseDto closeOrder(UUID organizationId, UUID llmOrderId, LlmOrderClosureRequestDto request);

    /**
     * Requests definitive closure of an undelivered credit order in LLM
     * using the default contract version.
     *
     * @param organizationId organization identifier
     * @param llmOrderId external order reference
     * @param holdId coin hold identifier from Accounting
     * @param reason closure reason code
     * @return the order closure response
     */
    default LlmOrderClosureResponseDto closeOrder(UUID organizationId, UUID llmOrderId, String holdId, String reason) {
        return closeOrder(organizationId, llmOrderId, new LlmOrderClosureRequestDto(holdId, reason));
    }
}
