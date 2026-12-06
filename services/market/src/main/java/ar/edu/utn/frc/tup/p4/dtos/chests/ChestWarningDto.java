package ar.edu.utn.frc.tup.p4.dtos.chests;

import ar.edu.utn.frc.tup.p4.models.enums.ChestRarity;
import ar.edu.utn.frc.tup.p4.models.enums.ChestWarningCode;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Warning about a chest configuration that does not prevent saving it.
 *
 * @param code stable warning code for the frontend
 * @param message warning text in Spanish
 * @param prizePosition position of the affected prize; empty when the
 *        warning is about the whole chest
 * @param rarity rarity whose weight the warning is about; empty otherwise
 */
@Schema(description = "Aviso sobre la configuración del cofre; no impide guardarlo")
public record ChestWarningDto(
        @JsonProperty("code")
        @Schema(description = "Código estable del aviso", example = "PRIZE_WORTH_MORE_THAN_CHEST")
        ChestWarningCode code,

        @JsonProperty("message")
        @Schema(description = "Texto del aviso", example = "El premio vale más que el cofre.")
        String message,

        @JsonProperty("prize_position")
        @Schema(description = "Posición del premio afectado; vacío si el aviso es del cofre entero", example = "0")
        Integer prizePosition,

        @JsonProperty("rarity")
        @Schema(description = "Rareza cuyo peso motiva el aviso; vacío en los demás avisos", example = "EPIC")
        ChestRarity rarity
) {
}
