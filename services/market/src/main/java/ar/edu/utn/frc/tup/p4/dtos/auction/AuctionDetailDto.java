package ar.edu.utn.frc.tup.p4.dtos.auction;

import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import tools.jackson.databind.JsonNode;

/**
 * One auction of a course read by its identifier, in any state reached after
 * opening (US-8397 / Task-12134). It carries the same fields as one item of
 * the open listing, so the best offer and the final phase follow the listing
 * rules, plus a nullable {@code result} block with the closure and settlement
 * facts the caller may see (Task-11468). Staff (professor, gestor, ADMIN) get
 * the live best amount, while a student never gets the live amount of a
 * sealed phase (in the final blind phase it gets the best amount frozen at
 * its start). No Accounting or hold data is part of this response.
 */
@Getter
public class AuctionDetailDto extends AuctionListItemDto {

    /**
     * Result and settlement of the auction, filtered by who reads it.
     * {@code null} while the auction is in preparation. The schema is a
     * nullable object, never a Java node type.
     */
    @JsonProperty("result")
    @Schema(description = "Resultado y liquidación de la subasta según quién consulta; null mientras la "
            + "subasta está en preparación")
    private final AuctionResultDto result;

    /**
     * Extends one flat auction response with the listing facts and the result.
     *
     * @param base              persisted auction response
     * @param bestBidValue      best offer node, {@code null} when it is not exposed
     * @param inFinalPhaseValue phase flag, {@code null} when it does not apply
     * @param resultValue       visible result, {@code null} in preparation
     */
    public AuctionDetailDto(AuctionResponseDto base, JsonNode bestBidValue, Boolean inFinalPhaseValue,
            AuctionResultDto resultValue) {
        super(base, bestBidValue, inFinalPhaseValue);
        this.result = resultValue;
    }

    /**
     * Maps one persisted auction, the listing facts and the result the caller
     * judged.
     *
     * @param auction      persisted aggregate
     * @param bestBid      best offer node, {@code null} when it is not exposed
     * @param inFinalPhase phase flag, {@code null} when it does not apply
     * @param result       visible result, {@code null} in preparation
     * @return the auction detail
     */
    public static AuctionDetailDto from(AuctionEntity auction, JsonNode bestBid, Boolean inFinalPhase,
            AuctionResultDto result) {
        return new AuctionDetailDto(AuctionResponseDto.from(auction), bestBid, inFinalPhase, result);
    }
}
