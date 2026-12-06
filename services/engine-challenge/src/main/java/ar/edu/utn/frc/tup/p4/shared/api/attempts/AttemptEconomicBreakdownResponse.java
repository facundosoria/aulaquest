package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.EconomicBreakdownSource;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/**
 * Authoritative economic breakdown (lives, coins, items and current account
 * state) for one attempt.
 *
 * @param attemptId attempt identifier
 * @param source origin or validity of the breakdown
 * @param resultRevision Motor academic result revision, or null
 * @param settlementStatus Accounting settlement status, or null
 * @param reversed whether Accounting reversed the settlement, or null
 * @param lives life effect block, or null for DISABLED/UNAVAILABLE/MISMATCH
 * @param coins coin effect block, or null for DISABLED/UNAVAILABLE/MISMATCH
 * @param items item effect block, or null for DISABLED/UNAVAILABLE/MISMATCH
 * @param accountNow current student account state; only for the owning student
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Authoritative economic breakdown of an attempt")
public record AttemptEconomicBreakdownResponse(
        @Schema(description = "Attempt identifier", format = "uuid")
        @JsonProperty("attempt_id")
        UUID attemptId,

        @Schema(description = "Source and validation status of the economic breakdown")
        EconomicBreakdownSource source,

        @Schema(description = "Motor academic result revision; null when not closed or disabled")
        @JsonProperty("result_revision")
        Integer resultRevision,

        @Schema(description = "Accounting settlement status; null when Accounting was not used")
        @JsonProperty("settlement_status")
        String settlementStatus,

        @Schema(description = "Whether Accounting reversed the settlement; null when Accounting was not used")
        Boolean reversed,

        @Schema(description = "Life effect block; null when disabled, unavailable or mismatched")
        AttemptEconomicLivesResponse lives,

        @Schema(description = "Coin effect block; null when disabled, unavailable or mismatched")
        AttemptEconomicCoinsResponse coins,

        @Schema(description = "Item effect block; null when disabled, unavailable or mismatched")
        AttemptEconomicItemsResponse items,

        @Schema(description = "Current student account state; returned only to the owning student, null for professor and admin")
        @JsonProperty("account_now")
        AttemptEconomicAccountNowResponse accountNow) {

    /**
     * Builds a DISABLED response with all blocks and account state null.
     *
     * @param attemptId attempt identifier
     * @return disabled response
     */
    public static AttemptEconomicBreakdownResponse disabled(UUID attemptId) {
        return new AttemptEconomicBreakdownResponse(
                attemptId, EconomicBreakdownSource.DISABLED, null, null, null, null, null, null, null);
    }

    /**
     * Builds a PENDING_CLOSURE response with all three blocks PENDING and
     * account state null.
     *
     * @param attemptId attempt identifier
     * @return pending-closure response
     */
    public static AttemptEconomicBreakdownResponse pendingClosure(UUID attemptId) {
        return new AttemptEconomicBreakdownResponse(
                attemptId,
                EconomicBreakdownSource.PENDING_CLOSURE,
                null,
                null,
                null,
                AttemptEconomicLivesResponse.pending(),
                AttemptEconomicCoinsResponse.pending(),
                AttemptEconomicItemsResponse.pending(),
                null);
    }

    /**
     * Builds an UNAVAILABLE response with all blocks and account state null.
     *
     * @param attemptId attempt identifier
     * @param resultRevision current Motor result revision
     * @return unavailable response
     */
    public static AttemptEconomicBreakdownResponse unavailable(UUID attemptId, Integer resultRevision) {
        return new AttemptEconomicBreakdownResponse(
                attemptId, EconomicBreakdownSource.UNAVAILABLE, resultRevision, null, null, null, null, null, null);
    }

    /**
     * Builds a MISMATCH response with all blocks and account state null.
     *
     * @param attemptId attempt identifier
     * @param resultRevision current Motor result revision
     * @return mismatch response
     */
    public static AttemptEconomicBreakdownResponse mismatch(UUID attemptId, Integer resultRevision) {
        return new AttemptEconomicBreakdownResponse(
                attemptId, EconomicBreakdownSource.MISMATCH, resultRevision, null, null, null, null, null, null);
    }
}
