package ar.edu.utn.frc.tup.p4.dtos.auction;

import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Ranking of an auction: one row per student with a current confirmed bid.
 *
 * @param mode bidding mode of the auction
 * @param totalBidders students with a current confirmed bid,
 *                     {@code null} when the viewer may not compare
 * @param myPosition position of the caller, {@code null} without a bid
 *                   or when positions are hidden
 * @param myAmount confirmed total of the caller, {@code null} without a bid
 * @param myPlacedAt moment the caller's total was confirmed,
 *                   {@code null} without a bid
 * @param missingToLead coins the caller still needs to take the first
 *                      place, {@code null} when leading, without a bid or
 *                      when positions are hidden or the auction is not OPEN
 * @param entries ranking rows, best first
 */
@Schema(description = "Ranking de una subasta: una fila por alumno con oferta confirmada vigente")
public record AuctionRankingDto(
        @Schema(description = "Modo de la subasta", example = "VISIBLE")
        AuctionMode mode,

        @JsonProperty("total_bidders")
        @Schema(description = "Alumnos con oferta confirmada vigente; null cuando el que consulta no puede comparar",
                example = "3", nullable = true)
        Integer totalBidders,

        @JsonProperty("my_position")
        @Schema(description = "Puesto del que consulta; null sin oferta o con posiciones ocultas",
                example = "2", nullable = true)
        Integer myPosition,

        @JsonProperty("my_amount")
        @Schema(description = "Monto confirmado del que consulta; null sin oferta", example = "120.00",
                nullable = true)
        BigDecimal myAmount,

        @JsonProperty("my_placed_at")
        @Schema(description = "Momento en que se confirmó el monto del que consulta; null sin oferta",
                example = "2026-10-30T14:05:12", nullable = true)
        LocalDateTime myPlacedAt,

        @JsonProperty("missing_to_lead")
        @Schema(description = "Monedas que le faltan para quedar primero (incluye el incremento mínimo); "
                + "null fuera de OPEN, si ya lidera, sin oferta o con posiciones ocultas", example = "31", nullable = true)
        Long missingToLead,

        @Schema(description = "Filas del ranking, ganador resuelto primero y luego por monto; en una subasta ciega, o en la fase "
                + "final ciega para un estudiante, solo la fila propia")
        List<Entry> entries
) {

    /**
     * One row of the ranking. The student identity is never exposed.
     *
     * @param position resolved winner first, then equal for tied amounts;
     *                 {@code null} when positions are hidden
     * @param displayName roster name ("Ana P." for a student), never {@code null}
     * @param amount confirmed total
     * @param placedAt moment the total was confirmed
     * @param me whether the row is the caller's
     */
    @Schema(description = "Fila del ranking de una subasta")
    public record Entry(
            @Schema(description = "Puesto; el ganador resuelto va primero, los otros empates comparten puesto; null si se oculta",
                    example = "1", nullable = true)
            Integer position,

            @JsonProperty("display_name")
            @Schema(description = "Nombre según Cursos: nombre e inicial del apellido para un estudiante; "
                    + "'Estudiante' si no se pudo resolver", example = "Valentina C.")
            String displayName,

            @Schema(description = "Monto total confirmado", example = "150.00")
            BigDecimal amount,

            @JsonProperty("placed_at")
            @Schema(description = "Momento en que se confirmó el monto", example = "2026-10-30T14:05:12")
            LocalDateTime placedAt,

            @JsonProperty("is_me")
            @Schema(description = "Si la fila es la del que consulta", example = "false")
            boolean me
    ) {
    }
}
