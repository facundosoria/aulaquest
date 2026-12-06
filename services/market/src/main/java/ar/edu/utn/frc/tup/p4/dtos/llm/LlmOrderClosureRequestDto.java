package ar.edu.utn.frc.tup.p4.dtos.llm;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Request body for closing an unfulfilled credit order
 * (contract {@code b8-candidate-1} / tpi-llm#434).
 *
 * @param contractVersion technical contract version
 * @param holdId coin hold identifier from Accounting
 * @param reason closure reason code
 */
public record LlmOrderClosureRequestDto(
        @JsonProperty(LlmOrderClosureConstants.FIELD_CONTRACT_VERSION) String contractVersion,
        @JsonProperty(LlmOrderClosureConstants.FIELD_HOLD_ID) String holdId,
        @JsonProperty(LlmOrderClosureConstants.FIELD_REASON) String reason
) {
    /**
     * Constructs a request using the default contract version.
     *
     * @param targetHoldId coin hold identifier
     * @param closureReason closure reason code
     */
    public LlmOrderClosureRequestDto(String targetHoldId, String closureReason) {
        this(LlmOrderClosureConstants.DEFAULT_CONTRACT_VERSION, targetHoldId, closureReason);
    }
}
