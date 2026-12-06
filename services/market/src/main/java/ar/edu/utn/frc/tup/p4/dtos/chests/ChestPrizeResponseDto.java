package ar.edu.utn.frc.tup.p4.dtos.chests;

import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRarity;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRewardKind;
import ar.edu.utn.frc.tup.p4.models.enums.ConsumptionRule;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;

import java.math.BigDecimal;

/**
 * Prize of a chest in the management view, with the frozen copy of its source
 * offer (DEC-032). A coins prize has no offer: its item fields are
 * {@code null} and its name is built from the amount.
 *
 * @param prizeId prize identifier
 * @param rewardKind kind of prize
 * @param position display position within the chest
 * @param rarity rarity in effect
 * @param suggestedRarity rarity suggested by value and chest price;
 *                        {@code null} for an XP prize, which has no value
 * @param probability chance of drawing this prize, as a percentage
 * @param sourceOfferId offer the configuration was copied from
 * @param itemValue offer price in coins at copy time; the amount of a coins
 *                  prize; {@code null} for an XP prize
 * @param coinAmount coins a coins prize gives; {@code null} for the other kinds
 * @param xpAmount XP an XP prize gives; {@code null} for the other kinds
 * @param itemType copied item type
 * @param name copied item name
 * @param description copied item description
 * @param charges copied shield charges
 * @param applicableChallenges copied shield or boost scope
 * @param usableInExams whether the copied shield or boost can be used in exams
 * @param multiplier copied boost multiplier
 * @param boostMode copied boost modality
 * @param durationMinutes copied boost duration in minutes
 * @param attempts copied evaluations covered by a per-exam boost
 * @param consumptionRule copied boost consumption rule
 * @param livesGranted copied lives granted by a life
 * @param creditsQuantity copied AI credits granted by an AI credits offer
 * @param iconShape copied icon shape (DEC-046)
 * @param iconVariant copied icon colour variant
 */
@Builder
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Premio del cofre con la copia congelada de su oferta de origen")
public record ChestPrizeResponseDto(
        @JsonProperty("prize_id")
        @Schema(description = "Identificador del premio", example = "11")
        Long prizeId,

        @JsonProperty("reward_kind")
        @Schema(description = "Clase de premio", example = "ITEM")
        ChestRewardKind rewardKind,

        @JsonProperty("position")
        @Schema(description = "Posición del premio en el cofre", example = "0")
        Integer position,

        @JsonProperty("rarity")
        @Schema(description = "Rareza vigente del premio", example = "RARE")
        ChestRarity rarity,

        @JsonProperty("suggested_rarity")
        @Schema(description = "Rareza sugerida por valor y precio del cofre; null en un premio de XP, que no tiene "
                + "valor en monedas", example = "COMMON")
        ChestRarity suggestedRarity,

        @JsonProperty("probability")
        @Schema(description = "Probabilidad de que salga este premio, en porcentaje", example = "25.00")
        BigDecimal probability,

        @JsonProperty("source_offer_id")
        @Schema(description = "Oferta de la que se copió la configuración", example = "7")
        Long sourceOfferId,

        @JsonProperty("item_value")
        @Schema(description = "Precio de la oferta al copiarla, en monedas; en un premio de monedas, su cantidad; "
                + "null en un premio de XP, que no tiene valor en monedas", example = "80")
        Integer itemValue,

        @JsonProperty("coin_amount")
        @Schema(description = "Monedas que da un premio de monedas; null en las otras clases", example = "150")
        Integer coinAmount,

        @JsonProperty("xp_amount")
        @Schema(description = "XP que da un premio de XP; null en las otras clases", example = "150")
        Integer xpAmount,

        @JsonProperty("item_type")
        @Schema(description = "Tipo de ítem copiado", example = "SHIELD")
        ItemType itemType,

        @JsonProperty("name")
        @Schema(description = "Nombre del ítem copiado", example = "Escudo de bronce")
        String name,

        @JsonProperty("description")
        @Schema(description = "Descripción del ítem copiado")
        String description,

        @JsonProperty("charges")
        @Schema(description = "Cargas del escudo", example = "3")
        Integer charges,

        @JsonProperty("applicable_challenges")
        @Schema(description = "Alcance del escudo o del boost", example = "ALL")
        ChallengeApplicability applicableChallenges,

        @JsonProperty("usable_in_exams")
        @Schema(description = "Si el escudo o el boost puede usarse en exámenes", example = "true")
        Boolean usableInExams,

        @JsonProperty("multiplier")
        @Schema(description = "Multiplicador del boost", example = "1.50")
        BigDecimal multiplier,

        @JsonProperty("boost_mode")
        @Schema(description = "Modalidad del boost", example = "TTL")
        BoostMode boostMode,

        @JsonProperty("duration_minutes")
        @Schema(description = "Duración del boost en minutos", example = "60")
        Integer durationMinutes,

        @JsonProperty("attempts")
        @Schema(description = "Evaluaciones que cubre un boost por examen", example = "2")
        Integer attempts,

        @JsonProperty("consumption_rule")
        @Schema(description = "Regla de consumo del boost", example = "ALWAYS_CONSUME")
        ConsumptionRule consumptionRule,

        @JsonProperty("lives_granted")
        @Schema(description = "Vidas que otorga el premio de vida", example = "1")
        Integer livesGranted,

        @JsonProperty("credits_quantity")
        @Schema(description = "Cantidad de créditos de IA que otorga el premio", example = "50")
        Integer creditsQuantity,

        @JsonProperty("icon_shape")
        @Schema(description = "Forma del ícono copiada de la oferta", example = "1")
        Integer iconShape,

        @JsonProperty("icon_variant")
        @Schema(description = "Color del ícono copiado de la oferta", example = "default",
                allowableValues = {"default", "azure", "amethyst", "amber", "emerald", "crimson"})
        String iconVariant
) {
}
