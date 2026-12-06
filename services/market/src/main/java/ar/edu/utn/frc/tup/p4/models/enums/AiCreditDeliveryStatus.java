package ar.edu.utn.frc.tup.p4.models.enums;

/**
 * Delivery status of an AI credit order towards LLM service.
 */
public enum AiCreditDeliveryStatus {

    /**
     * Initial state before payment is confirmed and delivery is requested.
     */
    NOT_REQUESTED,

    /**
     * Delivery requested and awaiting confirmation or retry.
     */
    PENDING,

    /**
     * Credits confirmed delivered by LLM service.
     */
    DELIVERED,

    /**
     * Delivery attempts exhausted or non-retryable failure.
     */
    FAILED
}
