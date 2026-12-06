package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.chests.ChestPrizeRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestRarityWeightsDto;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.common.FieldErrorApi;
import ar.edu.utn.frc.tup.p4.exceptions.ChestInvalidParametersException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.models.ItemIcon;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRarity;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRewardKind;
import lombok.NoArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Business rules of a chest (US-12002, DEC-031, DEC-032, DEC-035): validations
 * that depend on several fields or on the prize kind, the icon values, which
 * answer as those of an offer ({@link ItemIconRules}), and the suggested rarity.
 * Probabilities and warnings are computed by {@link ChestEvaluator}.
 *
 * <p>Structural checks live in the request DTOs (Task #12006).</p>
 */
@Component
@NoArgsConstructor
public class ChestRules {

    /** Field of the prize list. */
    public static final String FIELD_PRIZES = "prizes";

    /** Field of the rarity weights. */
    public static final String FIELD_WEIGHTS = "rarity_weights";

    /** Upper bound of the rare ratio, in halves: 1.5 = 3 / 2. */
    private static final long RARE_UPPER_HALVES = 3L;

    /** Upper bound of the epic ratio, in halves: 2.5 = 5 / 2. */
    private static final long EPIC_UPPER_HALVES = 5L;

    /** Message when the chest has no prizes. */
    public static final String MSG_NO_PRIZES = "El cofre necesita al menos un premio.";

    /** Message for an item prize without source offer. */
    public static final String MSG_OFFER_REQUIRED = "El premio de ítem necesita una oferta del curso.";

    /** Message for an item prize that carries an amount of coins. */
    public static final String MSG_ITEM_WITH_COINS = "Un premio de ítem no lleva cantidad de monedas.";

    /** Message for a coins prize that names an offer. */
    public static final String MSG_COINS_WITH_OFFER = "Un premio de monedas no lleva oferta.";

    /** Message for a coins prize without its amount. */
    public static final String MSG_COIN_AMOUNT_REQUIRED = "El premio de monedas necesita una cantidad.";

    /** Message for an item or coins prize that carries an amount of XP. */
    public static final String MSG_XP_ON_OTHER_KIND = "Solo un premio de XP lleva cantidad de XP.";

    /** Message for an XP prize that names an offer. */
    public static final String MSG_XP_WITH_OFFER = "Un premio de XP no lleva oferta.";

    /** Message for an XP prize that carries an amount of coins. */
    public static final String MSG_XP_WITH_COINS = "Un premio de XP no lleva cantidad de monedas.";

    /** Message for an XP prize without its amount. */
    public static final String MSG_XP_AMOUNT_REQUIRED = "El premio de XP necesita una cantidad.";

    /**
     * Message for an XP prize without rarity: XP has no value in coins, so
     * there is no suggestion and the professor picks it (DEC-031).
     */
    public static final String MSG_XP_RARITY_REQUIRED =
            "El premio de XP necesita una rareza: no hay rareza sugerida para el XP.";

    /** Message when no rarity with prizes has weight. */
    public static final String MSG_NOTHING_TO_DRAW =
            "Ninguna rareza con premios tiene peso: el cofre no se puede sortear.";

    /**
     * Validates the business rules that do not need the source offers and
     * reports every violation at once.
     *
     * @param request structurally valid chest request
     * @throws ChestInvalidParametersException with every violation, in request order
     */
    public void validate(ChestRequestDto request) {
        List<FieldErrorApi> errors = new ArrayList<>(
                ItemIconRules.violations(ItemIcon.CHEST_MAX_SHAPE, request.iconShape(), request.iconVariant(), true));
        List<ChestPrizeRequestDto> prizes = request.prizes();
        if (prizes.isEmpty()) {
            errors.add(FieldErrorApi.of(FIELD_PRIZES, MSG_NO_PRIZES, MarketErrorCode.VALIDATION_REQUIRED));
        }
        for (int index = 0; index < prizes.size(); index++) {
            errors.addAll(prizeViolations(FIELD_PRIZES + "[" + index + "].", prizes.get(index)));
        }
        if (!prizes.isEmpty() && noChosenRarityHasWeight(prizes, request.rarityWeights())) {
            errors.add(FieldErrorApi.of(FIELD_WEIGHTS, MSG_NOTHING_TO_DRAW, MarketErrorCode.VALIDATION_INVALID_VALUE));
        }
        if (!errors.isEmpty()) {
            throw new ChestInvalidParametersException(errors);
        }
    }

    /**
     * Checks the fields of one prize against its kind (DEC-035 H6): an item
     * names its offer and no amount, coins carry an amount and no offer, and
     * XP carries an amount and a rarity and no offer nor coins (DEC-031,
     * DEC-033). Only an XP prize carries an XP amount. Whether coins and XP
     * prizes are enabled is checked by {@link ChestPrizeResolver}.
     *
     * @param path field prefix of the prize, such as {@code prizes[0].}
     * @param prize requested prize
     * @return its violations, in field order
     */
    private static List<FieldErrorApi> prizeViolations(String path, ChestPrizeRequestDto prize) {
        List<FieldErrorApi> errors = switch (prize.rewardKind()) {
            case ITEM -> itemViolations(path, prize);
            case COINS -> coinsViolations(path, prize);
            case XP -> xpViolations(path, prize);
        };
        if (prize.rewardKind() != ChestRewardKind.XP && prize.xpAmount() != null) {
            errors.add(FieldErrorApi.of(path + "xp_amount", MSG_XP_ON_OTHER_KIND,
                    MarketErrorCode.VALIDATION_INVALID_VALUE));
        }
        return errors;
    }

    /**
     * Checks an XP prize: it carries its amount and a rarity, and names no
     * offer nor coins.
     *
     * @param path field prefix of the prize
     * @param prize requested XP prize
     * @return its violations, in field order
     */
    private static List<FieldErrorApi> xpViolations(String path, ChestPrizeRequestDto prize) {
        List<FieldErrorApi> errors = new ArrayList<>();
        if (prize.sourceOfferId() != null) {
            errors.add(FieldErrorApi.of(path + "source_offer_id", MSG_XP_WITH_OFFER,
                    MarketErrorCode.VALIDATION_INVALID_VALUE));
        }
        if (prize.coinAmount() != null) {
            errors.add(FieldErrorApi.of(path + "coin_amount", MSG_XP_WITH_COINS,
                    MarketErrorCode.VALIDATION_INVALID_VALUE));
        }
        if (prize.rarity() == null) {
            errors.add(FieldErrorApi.of(path + "rarity", MSG_XP_RARITY_REQUIRED,
                    MarketErrorCode.VALIDATION_REQUIRED));
        }
        if (prize.xpAmount() == null) {
            errors.add(FieldErrorApi.of(path + "xp_amount", MSG_XP_AMOUNT_REQUIRED,
                    MarketErrorCode.VALIDATION_REQUIRED));
        }
        return errors;
    }

    /**
     * Checks an item prize: it names its source offer and carries no amount.
     *
     * @param path field prefix of the prize
     * @param prize requested item prize
     * @return its violations, in field order
     */
    private static List<FieldErrorApi> itemViolations(String path, ChestPrizeRequestDto prize) {
        List<FieldErrorApi> errors = new ArrayList<>();
        if (prize.sourceOfferId() == null) {
            errors.add(FieldErrorApi.of(path + "source_offer_id", MSG_OFFER_REQUIRED,
                    MarketErrorCode.VALIDATION_REQUIRED));
        }
        if (prize.coinAmount() != null) {
            errors.add(FieldErrorApi.of(path + "coin_amount", MSG_ITEM_WITH_COINS,
                    MarketErrorCode.VALIDATION_INVALID_VALUE));
        }
        return errors;
    }

    /**
     * Checks a coins prize: it carries its amount and names no offer.
     *
     * @param path field prefix of the prize
     * @param prize requested coins prize
     * @return its violations, in field order
     */
    private static List<FieldErrorApi> coinsViolations(String path, ChestPrizeRequestDto prize) {
        List<FieldErrorApi> errors = new ArrayList<>();
        if (prize.sourceOfferId() != null) {
            errors.add(FieldErrorApi.of(path + "source_offer_id", MSG_COINS_WITH_OFFER,
                    MarketErrorCode.VALIDATION_INVALID_VALUE));
        }
        if (prize.coinAmount() == null) {
            errors.add(FieldErrorApi.of(path + "coin_amount", MSG_COIN_AMOUNT_REQUIRED,
                    MarketErrorCode.VALIDATION_REQUIRED));
        }
        return errors;
    }

    /**
     * Suggests the rarity of a prize by its value over the chest price
     * (DEC-032): below 1 common, 1 to below 1.5 rare, 1.5 to below 2.5 epic,
     * 2.5 or more legendary. Exact integer arithmetic, so the boundaries never
     * depend on rounding.
     *
     * @param itemValue prize value in coins
     * @param coinPrice chest price in coins, positive
     * @return suggested rarity
     */
    public ChestRarity suggestRarity(int itemValue, int coinPrice) {
        if (coinPrice <= 0) {
            throw new IllegalArgumentException("The chest price must be positive");
        }
        long doubleValue = 2L * itemValue;
        if (itemValue < coinPrice) {
            return ChestRarity.COMMON;
        }
        if (doubleValue < RARE_UPPER_HALVES * coinPrice) {
            return ChestRarity.RARE;
        }
        if (doubleValue < EPIC_UPPER_HALVES * coinPrice) {
            return ChestRarity.EPIC;
        }
        return ChestRarity.LEGENDARY;
    }

    /**
     * Tells whether every prize has a chosen rarity and none of them has
     * weight; a prize without rarity defers the check until its suggestion.
     *
     * @param prizes requested prizes
     * @param weights requested weights
     * @return true when the draw is already known to be impossible
     */
    private static boolean noChosenRarityHasWeight(List<ChestPrizeRequestDto> prizes, ChestRarityWeightsDto weights) {
        Set<ChestRarity> chosen = EnumSet.noneOf(ChestRarity.class);
        for (ChestPrizeRequestDto prize : prizes) {
            if (prize.rarity() == null) {
                return false;
            }
            chosen.add(prize.rarity());
        }
        return chosen.stream().mapToInt(rarity -> weightOf(weights, rarity)).sum() == 0;
    }

    /**
     * Returns the weight of a rarity.
     *
     * @param weights rarity weights
     * @param rarity rarity to read
     * @return its weight
     */
    private static int weightOf(ChestRarityWeightsDto weights, ChestRarity rarity) {
        return switch (rarity) {
            case COMMON -> weights.common();
            case RARE -> weights.rare();
            case EPIC -> weights.epic();
            case LEGENDARY -> weights.legendary();
        };
    }
}
