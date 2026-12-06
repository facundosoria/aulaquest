package ar.edu.utn.frc.tup.p4.dtos.chests;

import ar.edu.utn.frc.tup.p4.dtos.storefront.OfferConfigurationDto;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRarity;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRewardKind;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Prize of a published chest as the student sees it (US-12003): no value,
 * source offer or suggested rarity, and the probability only when the
 * professor shows it (CA2). A coins prize carries its amount and no item
 * configuration.
 *
 * @param prizeId prize identifier
 * @param rewardKind kind of prize
 * @param rarity rarity of the prize
 * @param probability chance of drawing it, as a percentage; absent when hidden
 * @param coinAmount coins a coins prize gives; {@code null} for the other kinds
 * @param xpAmount XP an XP prize gives; {@code null} for the other kinds
 * @param itemType copied item type
 * @param name copied item name
 * @param description copied item description
 * @param configuration copied item effect, as the store shows it
 * @param iconShape copied icon shape (DEC-046)
 * @param iconVariant copied icon colour variant
 */
@Builder
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Premio de un cofre en la vista del alumno")
public record ChestStudentPrizeDto(
        @JsonProperty("prize_id")
        @Schema(description = "Identificador del premio", example = "11")
        Long prizeId,

        @JsonProperty("reward_kind")
        @Schema(description = "Clase de premio", example = "ITEM")
        ChestRewardKind rewardKind,

        @JsonProperty("rarity")
        @Schema(description = "Rareza del premio", example = "RARE")
        ChestRarity rarity,

        @JsonInclude(JsonInclude.Include.NON_NULL)
        @JsonProperty("probability")
        @Schema(description = "Probabilidad de que salga este premio, en porcentaje con 2 decimales. Solo viene si el "
                + "profesor muestra las probabilidades. Se redondea por mayor resto: los premios de un cofre suman "
                + "exactamente 100,00, y un premio que puede salir nunca baja de 0,01 (ese 0,01 se descuenta del "
                + "premio más probable).", example = "25.00")
        BigDecimal probability,

        @JsonProperty("coin_amount")
        @Schema(description = "Monedas que da un premio de monedas; null en las otras clases", example = "150")
        Integer coinAmount,

        @JsonProperty("xp_amount")
        @Schema(description = "XP que da un premio de XP; null en las otras clases", example = "150")
        Integer xpAmount,

        @JsonProperty("item_type")
        @Schema(description = "Tipo de ítem", example = "SHIELD")
        ItemType itemType,

        @JsonProperty("name")
        @Schema(description = "Nombre del ítem", example = "Escudo de bronce")
        String name,

        @JsonProperty("description")
        @Schema(description = "Descripción del ítem")
        String description,

        @JsonProperty("configuration")
        @Schema(description = "Efecto del ítem, como en la tienda")
        OfferConfigurationDto configuration,

        @JsonProperty("icon_shape")
        @Schema(description = "Forma del ícono copiada de la oferta", example = "1")
        Integer iconShape,

        @JsonProperty("icon_variant")
        @Schema(description = "Color del ícono copiado de la oferta", example = "default",
                allowableValues = {"default", "azure", "amethyst", "amber", "emerald", "crimson"})
        String iconVariant
) {

    /** Decimals of a probability on the wire. */
    private static final int PROBABILITY_SCALE = 2;

    /**
     * Fixes the probability to 2 decimals without rounding, so the wire never
     * carries {@code 25} or {@code 1E+1}.
     *
     * @throws ArithmeticException when the probability has more than 2 decimals
     */
    @SuppressWarnings("PMD.UnusedAssignment")
    public ChestStudentPrizeDto {
        if (probability != null) {
            probability = probability.setScale(PROBABILITY_SCALE, RoundingMode.UNNECESSARY);
        }
    }
}
