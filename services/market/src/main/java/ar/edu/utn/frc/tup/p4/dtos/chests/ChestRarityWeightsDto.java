package ar.edu.utn.frc.tup.p4.dtos.chests;

import ar.edu.utn.frc.tup.p4.dtos.common.StrictIntegerDeserializer;
import ar.edu.utn.frc.tup.p4.entities.ChestEntity;
import ar.edu.utn.frc.tup.p4.models.ChestLimits;
import ar.edu.utn.frc.tup.p4.validation.RejectUnknownProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * Draw weights of the four chest rarities (DEC-032), sent whole or not at all.
 * Each weight is an exact integer from 0 to {@link ChestLimits#MAX_RARITY_WEIGHT}.
 *
 * @param common weight of the common rarity
 * @param rare weight of the rare rarity
 * @param epic weight of the epic rarity
 * @param legendary weight of the legendary rarity
 */
@RejectUnknownProperties
@Schema(description = "Pesos del sorteo de cada rareza; si no se envían valen 60 / 25 / 12 / 3")
public record ChestRarityWeightsDto(
        @NotNull
        @PositiveOrZero
        @Max(ChestLimits.MAX_RARITY_WEIGHT)
        @JsonDeserialize(using = StrictIntegerDeserializer.class)
        @JsonProperty("common")
        @Schema(description = "Peso de la rareza común", example = "60")
        Integer common,

        @NotNull
        @PositiveOrZero
        @Max(ChestLimits.MAX_RARITY_WEIGHT)
        @JsonDeserialize(using = StrictIntegerDeserializer.class)
        @JsonProperty("rare")
        @Schema(description = "Peso de la rareza rara", example = "25")
        Integer rare,

        @NotNull
        @PositiveOrZero
        @Max(ChestLimits.MAX_RARITY_WEIGHT)
        @JsonDeserialize(using = StrictIntegerDeserializer.class)
        @JsonProperty("epic")
        @Schema(description = "Peso de la rareza épica", example = "12")
        Integer epic,

        @NotNull
        @PositiveOrZero
        @Max(ChestLimits.MAX_RARITY_WEIGHT)
        @JsonDeserialize(using = StrictIntegerDeserializer.class)
        @JsonProperty("legendary")
        @Schema(description = "Peso de la rareza legendaria", example = "3")
        Integer legendary
) {

    /**
     * Returns the default weights of DEC-032.
     *
     * @return weights 60 / 25 / 12 / 3
     */
    public static ChestRarityWeightsDto defaults() {
        return new ChestRarityWeightsDto(ChestEntity.DEFAULT_WEIGHT_COMMON, ChestEntity.DEFAULT_WEIGHT_RARE,
                ChestEntity.DEFAULT_WEIGHT_EPIC, ChestEntity.DEFAULT_WEIGHT_LEGENDARY);
    }
}
