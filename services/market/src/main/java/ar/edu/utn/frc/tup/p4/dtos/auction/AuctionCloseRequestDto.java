package ar.edu.utn.frc.tup.p4.dtos.auction;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Documented body of the manual close of an open auction (US-8397). The
 * endpoint reads the
 * raw JSON to reject unknown fields, so this class only describes the
 * contract.
 */
@Getter
@NoArgsConstructor
@Setter
@Schema(name = "AuctionCloseRequestDto", description = "Closes an open auction before its scheduled end")
public class AuctionCloseRequestDto {

    /** Version of the auction last read by the client. */
    @JsonProperty("version")
    @Schema(description = "Version last read; a mismatch answers 409", example = "1",
            requiredMode = Schema.RequiredMode.REQUIRED)
    private Long version;
}
