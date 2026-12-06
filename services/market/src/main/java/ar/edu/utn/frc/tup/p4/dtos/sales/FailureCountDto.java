package ar.edu.utn.frc.tup.p4.dtos.sales;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Failed purchases of one reason inside a course sales summary.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Failed purchases of the course grouped by reason")
public class FailureCountDto {

    /**
     * Why the purchases failed.
     */
    @Schema(description = "Failure reason: INSUFFICIENT_FUNDS, ITEM_PROVISION_FAILED, HOLD_NOT_SETTLED, "
            + "CONFIRMATION_DEADLINE_EXCEEDED or EXPIRED",
            example = "INSUFFICIENT_FUNDS")
    private String reason;

    /**
     * Number of purchases that failed for the reason.
     */
    @Schema(description = "Failed purchases with this reason", example = "3")
    private long count;
}
