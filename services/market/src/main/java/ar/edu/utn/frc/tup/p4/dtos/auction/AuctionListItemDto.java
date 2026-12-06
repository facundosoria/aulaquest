package ar.edu.utn.frc.tup.p4.dtos.auction;

import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;

/**
 * One open auction of a course listing (US-5347 T04). It reuses the flat
 * launch response and adds the two facts only the listing judges: the best
 * offer, which depends on the phase and on the caller, and whether a
 * visible auction already runs its final blind phase. Staff (professor,
 * gestor, ADMIN) get only the live best amount, never a bidder identity;
 * a student never gets the live amount of a sealed phase, only the best amount
 * frozen at the start of the final blind phase.
 */
@Getter
public class AuctionListItemDto extends AuctionResponseDto {

    /**
     * Best confirmed amount, {@code null} when there is none to show. Staff
     * get the live amount in every phase; a student gets the live amount
     * before the final phase, the amount frozen at the start of the final
     * blind phase inside it ({@code null} when no revision was confirmed
     * before that start), and no property in a blind auction.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonProperty("best_bid")
    @Schema(description = "Mejor oferta confirmada de la subasta, null cuando no hay oferta para mostrar. "
            + "El staff (profesor, gestor, ADMIN) recibe el valor vigente en toda fase, siempre sin "
            + "identidades. Un estudiante recibe el valor vigente antes de la fase final; en la fase final "
            + "ciega, la mejor oferta congelada al inicio de esa fase (null si no hubo ofertas confirmadas "
            + "antes); en la subasta ciega la propiedad se omite",
            types = {"number", "null"}, implementation = BigDecimal.class)
    private final JsonNode bestBid;

    /**
     * Whether a visible auction is already inside its final blind phase;
     * {@code null} in a blind auction, which has no final phase.
     */
    @JsonProperty("in_final_phase")
    @Schema(description = "Indica si la subasta visible está en su fase final ciega; "
            + "no aplica (null) en la subasta ciega", example = "true")
    private final Boolean inFinalPhase;

    /**
     * Extends one flat auction response with the list-only facts.
     *
     * @param base persisted auction response
     * @param bestBidValue best offer node, {@code null} when the phase hides it
     *                     from the caller
     * @param inFinalPhaseValue phase flag, {@code null} without a final phase
     */
    public AuctionListItemDto(AuctionResponseDto base, JsonNode bestBidValue, Boolean inFinalPhaseValue) {
        super(base);
        this.bestBid = bestBidValue;
        this.inFinalPhase = inFinalPhaseValue;
    }

    /**
     * Maps one persisted auction and its listing facts.
     *
     * @param auction      persisted aggregate
     * @param bestBid      best offer node, {@code null} when the phase hides it
     *                     from the caller
     * @param inFinalPhase phase flag, {@code null} when the mode has no final phase
     * @return one list item
     */
    public static AuctionListItemDto from(AuctionEntity auction, JsonNode bestBid, Boolean inFinalPhase) {
        return new AuctionListItemDto(AuctionResponseDto.from(auction), bestBid, inFinalPhase);
    }
}
