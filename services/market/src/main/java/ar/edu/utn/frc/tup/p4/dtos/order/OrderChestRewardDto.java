package ar.edu.utn.frc.tup.p4.dtos.order;

import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.ChestOrderDrawEntity;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRarity;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRewardKind;
import ar.edu.utn.frc.tup.p4.models.enums.ConsumptionRule;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

/**
 * Read DTO representing the random prize drawn and saved in a chest order
 * (US-12004 T01 / Task #12016).
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(description = "Detalle del premio de cofre sorteado y guardado en la orden")
public class OrderChestRewardDto {

    /**
     * Identifier of the drawn prize in {@code chest_rewards}.
     */
    @Schema(description = "Identificador del premio sorteado", example = "10")
    @JsonProperty("reward_id")
    private Long rewardId;

    /**
     * Identifier of the purchased chest.
     */
    @Schema(description = "Identificador del cofre comprado", example = "5")
    @JsonProperty("chest_id")
    private Long chestId;

    /**
     * Display name of the cofre at draw time.
     */
    @Schema(description = "Nombre del cofre al momento de la compra", example = "Cofre de Oro")
    @JsonProperty("chest_name")
    private String chestName;

    /**
     * Display name of the drawn item prize.
     */
    @Schema(description = "Nombre del premio sorteado", example = "Escudo protector")
    @JsonProperty("reward_name")
    private String rewardName;

    /**
     * Rarity tier drawn according to the chest weights.
     */
    @Schema(description = "Rareza sorteada", example = "EPIC")
    @JsonProperty("rarity")
    private ChestRarity rarity;

    /**
     * Kind of the drawn prize: an item, coins credited by Accounting (DEC-034)
     * or XP credited by Roadmap (DEC-033).
     */
    @Schema(description = "Clase de premio sorteado: ITEM, COINS o XP", example = "ITEM")
    @JsonProperty("reward_kind")
    private ChestRewardKind rewardKind;

    /**
     * Coins of a drawn coins prize; absent for an item.
     */
    @Schema(description = "Monedas del premio sorteado; solo en un premio de monedas", example = "150")
    @JsonProperty("coin_amount")
    private Integer coinAmount;

    /**
     * XP of a drawn XP prize; absent for the other kinds.
     */
    @Schema(description = "XP del premio sorteado; solo en un premio de XP", example = "150")
    @JsonProperty("xp_amount")
    private Integer xpAmount;

    /**
     * Item category of the drawn prize.
     */
    @Schema(description = "Tipo de item del premio", example = "SHIELD")
    @JsonProperty("item_type")
    private ItemType itemType;

    /**
     * Coin value snapshot of the source offer at copy time.
     */
    @Schema(description = "Valor de referencia en monedas", example = "100")
    @JsonProperty("item_value")
    private Integer itemValue;

    /**
     * Shield charges, when applicable.
     */
    @Schema(description = "Cargas del escudo", example = "3")
    @JsonProperty("charges")
    private Integer charges;

    /**
     * Scope of a shield or a boost, when applicable.
     */
    @Schema(description = "Alcance de desafíos del escudo o del boost", example = "ALL")
    @JsonProperty("applicable_challenges")
    private ChallengeApplicability applicableChallenges;

    /** Whether the copied shield or boost can be used in exams. */
    @Schema(description = "Si el escudo o el boost puede usarse en exámenes", example = "true")
    @JsonProperty("usable_in_exams")
    private Boolean usableInExams;

    /**
     * Boost multiplier, when applicable.
     */
    @Schema(description = "Multiplicador del boost", example = "2.00")
    @JsonProperty("multiplier")
    private BigDecimal multiplier;

    /**
     * Boost mode: TTL or PER_EXAM.
     */
    @Schema(description = "Modo de consumo del boost", example = "PER_EXAM")
    @JsonProperty("boost_mode")
    private BoostMode boostMode;

    /**
     * Boost validity in minutes for TTL mode.
     */
    @Schema(description = "Duracion en minutos para boost TTL", example = "60")
    @JsonProperty("duration_minutes")
    private Integer durationMinutes;

    /**
     * Boost evaluations covered in PER_EXAM mode.
     */
    @Schema(description = "Intentos cubiertos por el boost", example = "3")
    @JsonProperty("attempts")
    private Integer attempts;

    /**
     * Boost consumption rule.
     */
    @Schema(description = "Regla de consumo del boost", example = "ALWAYS_CONSUME")
    @JsonProperty("consumption_rule")
    private ConsumptionRule consumptionRule;

    /**
     * Lives granted for life prizes.
     */
    @Schema(description = "Vidas otorgadas por el premio", example = "1")
    @JsonProperty("lives_granted")
    private Integer livesGranted;

    /**
     * AI credits granted by the drawn prize.
     */
    @Schema(description = "Créditos de IA otorgados por el premio", example = "50")
    @JsonProperty("credits_quantity")
    private Integer creditsQuantity;

    /**
     * Icon shape of the drawn prize, copied from the chest prize (DEC-046).
     */
    @Schema(description = "Forma del ícono del premio", example = "1")
    @JsonProperty("icon_shape")
    private Integer iconShape;

    /**
     * Icon colour variant of the drawn prize.
     */
    @Schema(description = "Color del ícono del premio", example = "default",
            allowableValues = {"default", "azure", "amethyst", "amber", "emerald", "crimson"})
    @JsonProperty("icon_variant")
    private String iconVariant;

    /**
     * Converts a persisted {@link ChestOrderDrawEntity} into this read DTO.
     *
     * @param draw the draw entity, may be {@code null}
     * @return the read DTO, or {@code null} when {@code draw} is {@code null}
     */
    public static OrderChestRewardDto fromEntity(ChestOrderDrawEntity draw) {
        if (draw == null) {
            return null;
        }
        AuctionItemSnapshot s = draw.getItemSnapshot();
        return OrderChestRewardDto.builder()
                .rewardId(draw.getRewardId())
                .chestId(draw.getChestId())
                .chestName(draw.getChestName())
                .rewardName(draw.getRewardName())
                .rarity(draw.getRarity())
                .rewardKind(draw.getRewardKind())
                .coinAmount(draw.getCoinAmount())
                .xpAmount(draw.getXpAmount())
                .itemValue(draw.getItemValue())
                .itemType(s != null ? s.getItemType() : null)
                .charges(s != null ? s.getCharges() : null)
                .applicableChallenges(s != null ? s.getApplicableChallenges() : null)
                .usableInExams(s == null ? null : s.getUsableInExams())
                .multiplier(s != null ? s.getMultiplier() : null)
                .boostMode(s != null ? s.getBoostMode() : null)
                .durationMinutes(s != null ? s.getDurationMinutes() : null)
                .attempts(s != null ? s.getAttempts() : null)
                .consumptionRule(s != null ? s.getConsumptionRule() : null)
                .livesGranted(s != null ? s.getLivesGranted() : null)
                .creditsQuantity(s != null ? s.getCreditsQuantity() : null)
                .iconShape(s != null ? s.getIconShape() : null)
                .iconVariant(s != null ? s.getIconVariant() : null)
                .build();
    }
}
