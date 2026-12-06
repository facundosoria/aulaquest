package ar.edu.utn.frc.tup.p4.dtos.auction;

import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidHistoryStatus;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * One offer of the staff bid history of an auction.
 *
 * @param bidId identity of the offer (the confirmed bid revision)
 * @param studentId bidding student
 * @param displayName name from the Cursos roster, or {@code null}
 * @param amount confirmed total of the offer
 * @param placedAt moment the offer was confirmed
 * @param status state of the offer
 */
@Schema(description = "Oferta confirmada de una subasta, vista por el staff")
public record AuctionBidHistoryItemDto(
        @JsonProperty("bid_id")
        @Schema(description = "Identificador de la oferta (revisión confirmada de la puja)", example = "31")
        Long bidId,

        @JsonProperty("student_id")
        @Schema(description = "Identificador del alumno", example = "u-123")
        String studentId,

        @JsonProperty("display_name")
        @Schema(description = "Nombre del alumno según Cursos; null si no se pudo resolver",
                example = "Ana Pérez", nullable = true)
        String displayName,

        @JsonProperty("amount")
        @Schema(description = "Monto total ofertado, visible aun en subastas a ciegas", example = "120.00")
        BigDecimal amount,

        @JsonProperty("placed_at")
        @Schema(description = "Momento en que se confirmó la oferta", example = "2026-10-30T14:05:12")
        LocalDateTime placedAt,

        @JsonProperty("status")
        @Schema(description = "ACTIVE, REPLACED, WITHDRAWN o WINNING", example = "ACTIVE")
        AuctionBidHistoryStatus status
) {
}
