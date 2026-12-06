package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.EconomicBlockStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * Item effect block of an attempt's economic breakdown.
 *
 * @param status block confirmation status (CONFIRMED, PENDING, UNKNOWN)
 * @param summary per-item-instance aggregated summary; null unless CONFIRMED
 * @param entries sequence-ordered transition entries; null unless CONFIRMED
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Item effect block of the attempt economic breakdown")
public record AttemptEconomicItemsResponse(
        @Schema(description = "Block confirmation status")
        EconomicBlockStatus status,

        @Schema(description = "Per-item-instance aggregated summary; null unless CONFIRMED")
        List<AttemptEconomicItemSummaryResponse> summary,

        @Schema(description = "Sequence-ordered transition entries; null unless CONFIRMED")
        List<AttemptEconomicItemEntryResponse> entries) {

    /**
     * Builds a pending items block with null summary and entries.
     *
     * @return pending items block
     */
    public static AttemptEconomicItemsResponse pending() {
        return new AttemptEconomicItemsResponse(EconomicBlockStatus.PENDING, null, null);
    }

    /**
     * Builds an unknown items block with null summary and entries.
     *
     * @return unknown items block
     */
    public static AttemptEconomicItemsResponse unknown() {
        return new AttemptEconomicItemsResponse(EconomicBlockStatus.UNKNOWN, null, null);
    }
}
