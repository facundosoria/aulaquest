package ar.edu.utn.frc.tup.p4.dtos.auction;

import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Getter;

import java.time.LocalDateTime;

/**
 * One settlement step as the administrator sees it (US-8397 / Task-8419,
 * decision D2.4). It carries the attempt data the administrator needs to decide
 * and never a hold id or an event id.
 */
@Getter
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(description = "Paso de la liquidación de una subasta, con su avance de reintentos; solo para ADMIN")
public class AuctionSettlementAdminStepDto {

    /** Kind of step. */
    @JsonProperty("step_type")
    @Schema(description = "Tipo de paso: cobro, entrega del ítem o devolución de una oferta",
            requiredMode = Schema.RequiredMode.REQUIRED)
    private final AuctionSettlementStepType stepType;

    /** Bid the step settles. */
    @JsonProperty("bid_id")
    @Schema(description = "Oferta que liquida el paso", requiredMode = Schema.RequiredMode.REQUIRED)
    private final Long bidId;

    /** Progress of the step. */
    @JsonProperty("status")
    @Schema(description = "Estado del paso", requiredMode = Schema.RequiredMode.REQUIRED)
    private final AuctionSettlementStepStatus status;

    /** Commands sent so far. */
    @JsonProperty("attempts")
    @Schema(description = "Comandos enviados para el paso en el presupuesto vigente",
            requiredMode = Schema.RequiredMode.REQUIRED)
    private final int attempts;

    /** Last error recorded. */
    @JsonProperty("last_error")
    @Schema(description = "Último error registrado; ausente si no hubo")
    private final String lastError;

    /** When the step is due again. */
    @JsonProperty("next_attempt_at")
    @Schema(description = "Momento del próximo reintento; ausente si no hay reintento programado")
    private final LocalDateTime nextAttemptAt;
}
