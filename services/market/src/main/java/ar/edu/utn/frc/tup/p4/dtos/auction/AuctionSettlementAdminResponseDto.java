package ar.edu.utn.frc.tup.p4.dtos.auction;

import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementAdminActionType;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Getter;

import java.util.List;
import java.util.UUID;

/**
 * Result of an administrator's action on a failed auction settlement
 * (US-8397 / Task-8419, decision D2.4): the action, whether it changed
 * something and the current state of the settlement. A repeated action answers
 * the same summary with {@code applied = false} and sends nothing twice.
 */
@Getter
@Builder
@Schema(description = "Acción del administrador sobre la liquidación de una subasta y su estado actual")
public class AuctionSettlementAdminResponseDto {

    /** Auction the action was taken on. */
    @JsonProperty("auction_id")
    @Schema(description = "Identificador de la subasta", requiredMode = Schema.RequiredMode.REQUIRED)
    private final UUID auctionId;

    /** Action requested. */
    @JsonProperty("action")
    @Schema(description = "Acción solicitada", requiredMode = Schema.RequiredMode.REQUIRED)
    private final AuctionSettlementAdminActionType action;

    /** Whether the action changed the settlement. */
    @JsonProperty("applied")
    @Schema(description = "true si la acción cambió la liquidación; false si ya estaba en efecto",
            requiredMode = Schema.RequiredMode.REQUIRED)
    private final boolean applied;

    /** Current state of the auction. */
    @JsonProperty("status")
    @Schema(description = "Estado actual de la subasta", requiredMode = Schema.RequiredMode.REQUIRED)
    private final AuctionStatus status;

    /** Current steps of the settlement. */
    @JsonProperty("steps")
    @Schema(description = "Pasos de la liquidación en orden de registro", requiredMode = Schema.RequiredMode.REQUIRED)
    private final List<AuctionSettlementAdminStepDto> steps;
}
