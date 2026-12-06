package ar.edu.utn.frc.tup.p4.models;

import java.time.LocalDateTime;

/**
 * What LLM answered when it closed an AI credits order for good without
 * delivering it (tpi-llm#434). Kept on the order before the refund is
 * requested, and its state travels to Accounting as {@code llm_order_status},
 * opaque audit data.
 *
 * <p>The closure operation is not in the B8 contract yet: whatever calls
 * {@code AiCreditRefundService.requestRefund} must have LLM's confirmation,
 * because refunding before the closure lets a late delivery leave the student
 * with both the coins and the credits.</p>
 *
 * @param llmOrderStatus terminal state LLM reported (e.g. {@code
 *        CLOSED_UNDELIVERED}), or {@code null}
 * @param closedAt when LLM closed the order, or {@code null} when not reported
 */
public record AiCreditClosureEvidence(String llmOrderStatus, LocalDateTime closedAt) {

    /** Longest terminal state Accounting accepts in {@code llm_order_status}. */
    public static final int LLM_ORDER_STATUS_MAX_LENGTH = 64;

    /**
     * Validates the evidence.
     *
     * @throws IllegalArgumentException if the state is blank or longer than 64
     *        characters
     */
    public AiCreditClosureEvidence {
        if (llmOrderStatus != null
                && (llmOrderStatus.isBlank() || llmOrderStatus.length() > LLM_ORDER_STATUS_MAX_LENGTH)) {
            throw new IllegalArgumentException(
                    "llmOrderStatus must have 1 to " + LLM_ORDER_STATUS_MAX_LENGTH + " characters when present");
        }
    }
}
