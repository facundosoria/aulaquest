package ar.edu.utn.frc.tup.p4.dtos.auction;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Documented body of a draft, scheduled or open auction cancellation
 * (US-8394 T02, Task-8409; US-8398 T01, Task-8420). The endpoint reads the
 * raw JSON to reject unknown fields, so this class only describes the
 * contract.
 */
@Getter
@NoArgsConstructor
@Setter
@Schema(name = "AuctionCancelRequestDto", description = "Cancels a draft, scheduled or open auction")
public class AuctionCancelRequestDto {

    /** Version of the auction last read by the client. */
    @JsonProperty("version")
    @Schema(description = "Version last read; a mismatch answers 409", example = "1",
            requiredMode = Schema.RequiredMode.REQUIRED)
    private Long version;
}
