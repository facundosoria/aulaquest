package ar.edu.utn.frc.tup.p4.dtos.chests;

import ar.edu.utn.frc.tup.p4.dtos.common.StrictIntegerDeserializer;
import ar.edu.utn.frc.tup.p4.dtos.common.StrictLongDeserializer;
import ar.edu.utn.frc.tup.p4.models.ChestLimits;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRarity;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRewardKind;
import ar.edu.utn.frc.tup.p4.validation.RejectUnknownProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Positive;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * Prize of a chest request. Its position is its index in the list.
 *
 * <p>Which of {@code sourceOfferId}, {@code coinAmount} and {@code xpAmount}
 * is required, whether the rarity is, and which kinds are accepted, depends
 * on the kind and is checked by the chest rules (Task #12007, DEC-035 H6).</p>
 *
 * @param rewardKind kind of prize; {@code ITEM} when omitted
 * @param sourceOfferId course offer whose configuration an item prize copies
 * @param coinAmount coins a coins prize gives, at most
 *                   {@link ChestLimits#MAX_COIN_PRIZE}
 * @param rarity rarity chosen by the professor; empty means the suggested
 *               one, except for an XP prize, which has no suggestion
 * @param xpAmount XP an XP prize gives, at most
 *                 {@link ChestLimits#MAX_XP_PRIZE}
 */
@RejectUnknownProperties
@Schema(description = "Premio del cofre; su posición es el orden en la lista")
public record ChestPrizeRequestDto(
        @JsonProperty("reward_kind")
        @Schema(description = "Clase de premio: ITEM, COINS o XP", example = "ITEM", defaultValue = "ITEM")
        ChestRewardKind rewardKind,

        @Positive
        @JsonDeserialize(using = StrictLongDeserializer.class)
        @JsonProperty("source_offer_id")
        @Schema(description = "Oferta del curso cuya configuración copia el premio; solo para ITEM", example = "7")
        Long sourceOfferId,

        @Positive
        @Max(value = ChestLimits.MAX_COIN_PRIZE, message = "La cantidad de monedas no puede superar las 999.999.")
        @JsonDeserialize(using = StrictIntegerDeserializer.class)
        @JsonProperty("coin_amount")
        @Schema(description = "Monedas que da un premio de monedas; solo para COINS", example = "150",
                minimum = "1", maximum = "999999")
        Integer coinAmount,

        @JsonProperty("rarity")
        @Schema(description = "Rareza elegida; si se omite se usa la sugerida por valor y precio. "
                + "Obligatoria en un premio de XP, que no tiene sugerencia", example = "RARE")
        ChestRarity rarity,

        @Positive
        @Max(value = ChestLimits.MAX_XP_PRIZE, message = "La cantidad de XP no puede superar los 999.999.")
        @JsonDeserialize(using = StrictIntegerDeserializer.class)
        @JsonProperty("xp_amount")
        @Schema(description = "XP que da un premio de XP; solo para XP", example = "150",
                minimum = "1", maximum = "999999")
        Integer xpAmount
) {

    /**
     * Builds an item or coins prize, which carries no XP amount.
     *
     * @param kind kind of prize; {@code ITEM} when omitted
     * @param offerId course offer whose configuration an item prize copies
     * @param coins coins a coins prize gives
     * @param chosenRarity rarity chosen by the professor; empty means the
     *                     suggested one
     */
    public ChestPrizeRequestDto(ChestRewardKind kind, Long offerId, Integer coins, ChestRarity chosenRarity) {
        this(kind, offerId, coins, chosenRarity, null);
    }

    /**
     * Applies the default prize kind.
     */
    public ChestPrizeRequestDto {
        if (rewardKind == null) {
            rewardKind = ChestRewardKind.ITEM;
        }
    }
}
