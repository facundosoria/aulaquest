package ar.edu.utn.frc.tup.p4.dtos.auction;

import ar.edu.utn.frc.tup.p4.models.enums.AuctionResultStepStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;

/**
 * Status of one settlement step, visible to course staff only (US-8397 /
 * Task-11468). It carries no hold, no event id and no retry data.
 */
@Getter
@Schema(description = "Estado de un paso de la liquidación; solo para el staff del curso")
public class AuctionResultStepDto {

    /** Kind of step. */
    @JsonProperty("step_type")
    @Schema(description = "Tipo de paso: cobro, entrega del ítem, devolución a un perdedor o cobro a un perdedor")
    private final AuctionSettlementStepType stepType;

    /** Public status of the step. */
    @JsonProperty("status")
    @Schema(description = "Estado del paso")
    private final AuctionResultStepStatus status;

    /**
     * Builds one step entry.
     *
     * @param stepTypeValue kind of step
     * @param statusValue   public status of the step
     */
    public AuctionResultStepDto(AuctionSettlementStepType stepTypeValue,
            AuctionResultStepStatus statusValue) {
        this.stepType = stepTypeValue;
        this.status = statusValue;
    }
}
