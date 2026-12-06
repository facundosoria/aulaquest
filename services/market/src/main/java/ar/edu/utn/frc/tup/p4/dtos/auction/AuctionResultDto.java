package ar.edu.utn.frc.tup.p4.dtos.auction;

import ar.edu.utn.frc.tup.p4.models.enums.AuctionResultOutcome;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionResultState;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionResultStepStatus;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Getter;

import java.math.BigDecimal;
import java.util.List;

/**
 * Result and settlement of an auction as the caller may see it (US-8397 /
 * Task-11468, decision D4). Only {@code state} is always present: the winner
 * adds the own outcome, final amount, charge and delivery status; a loser adds
 * the own release status, or the own charge status when the losing bids pay
 * (DEC-048); course staff adds the winner, the final amount and
 * every step. Absent fields are omitted. It never carries other bids, blind
 * amounts, hold ids or event ids.
 */
@Getter
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(description = "Resultado y liquidación de la subasta según quién consulta", types = {"object", "null"})
public class AuctionResultDto {

    /** Public state of the auction. */
    @JsonProperty("state")
    @Schema(description = "Estado público de la subasta", requiredMode = Schema.RequiredMode.REQUIRED)
    private final AuctionResultState state;

    /** Own outcome of a student who bid. */
    @JsonProperty("outcome")
    @Schema(description = "Resultado propio del estudiante que ofertó; ausente si no ofertó o aún no hay ganador")
    private final AuctionResultOutcome outcome;

    /** Final amount, for the winner and staff only. */
    @JsonProperty("final_amount")
    @Schema(description = "Monto final; solo para el ganador y el staff")
    private final BigDecimal finalAmount;

    /** Charge status of the winner, or of a loser when the losing bids pay. */
    @JsonProperty("charge_status")
    @Schema(description = "Estado del cobro; para el ganador, y para un perdedor cuando la subasta cobra "
            + "las ofertas perdedoras (losing_bids_pay)")
    private final AuctionResultStepStatus chargeStatus;

    /** Delivery status of the winner. */
    @JsonProperty("delivery_status")
    @Schema(description = "Estado de la entrega del ítem; solo para el ganador")
    private final AuctionResultStepStatus deliveryStatus;

    /** Release status of a loser, absent when the losing bids pay. */
    @JsonProperty("release_status")
    @Schema(description = "Estado de la devolución de la propia oferta; solo para un perdedor de una subasta "
            + "que no cobra las ofertas perdedoras")
    private final AuctionResultStepStatus releaseStatus;

    /** Winning bid, for staff only. */
    @JsonProperty("winner_bid_id")
    @Schema(description = "Oferta ganadora; solo para el staff")
    private final Long winnerBidId;

    /** Winning student, for staff only. */
    @JsonProperty("winner_student_id")
    @Schema(description = "Estudiante ganador; solo para el staff")
    private final String winnerStudentId;

    /** Every settlement step, for staff only. */
    @JsonProperty("steps")
    @Schema(description = "Estado de cada paso de la liquidación; solo para el staff")
    private final List<AuctionResultStepDto> steps;
}
