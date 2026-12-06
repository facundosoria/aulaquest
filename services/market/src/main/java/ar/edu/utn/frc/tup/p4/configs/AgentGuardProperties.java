package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.models.CatalogOfferLimits;
import ar.edu.utn.frc.tup.p4.models.ChestLimits;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Limits the agent guard applies to the drafts an AI agent creates on behalf
 * of a professor ({@code market.agent.*}). Every default is deliberately low:
 * the base templates cost between 300 and 500 coins, so an agent may propose
 * at most twice the most expensive one, and a human reviews and activates
 * every draft in the UI. The values only narrow what the services accept;
 * they never widen it.
 *
 * <p>{@link ItemType#AI_CREDITS} (real LLM cost) and
 * {@link ItemType#BOOST_COINS} (multiplies the coins students earn) are never
 * allowed, whatever {@link #allowedItemTypes} says.</p>
 */
@Component
@Validated
@ConfigurationProperties(prefix = "market.agent")
@Getter
@Setter
@NoArgsConstructor
public class AgentGuardProperties {

    /** Item types an agent may never put on sale, as a prize or as a reward. */
    public static final Set<ItemType> NEVER_ALLOWED = EnumSet.of(ItemType.AI_CREDITS, ItemType.BOOST_COINS);

    /** Default highest coin price of an offer or a chest, and highest auction base. */
    public static final int DEFAULT_MAX_COIN_PRICE = 1000;

    /** Default highest stock of an offer; an agent offer always has a finite stock. */
    public static final int DEFAULT_MAX_TOTAL_STOCK = 50;

    /** Default longest name or title. */
    public static final int DEFAULT_MAX_NAME_LENGTH = 50;

    /** Default longest description. */
    public static final int DEFAULT_MAX_DESCRIPTION_LENGTH = 300;

    /** Default largest number of prizes in a chest. */
    public static final int DEFAULT_MAX_CHEST_PRIZES = 10;

    /** Default highest number of chests a student may buy per period. */
    public static final int DEFAULT_MAX_CHEST_PURCHASES_PER_STUDENT = 3;

    /** Default highest target of a collective goal, in coins. */
    public static final int DEFAULT_MAX_GOAL_TARGET = 5000;

    /** Default highest per-student contribution amount of a goal, in coins. */
    public static final int DEFAULT_MAX_GOAL_CONTRIBUTION = 500;

    /** Default highest minimum increment of a visible auction, in coins. */
    public static final int DEFAULT_MAX_AUCTION_INCREMENT = 100;

    /** Default highest boost multiplier. */
    public static final BigDecimal DEFAULT_MAX_BOOST_MULTIPLIER = new BigDecimal("2.00");

    /** Default highest number of lives one life item grants. */
    public static final int DEFAULT_MAX_LIVES_GRANTED = 2;

    /** Default highest number of charges of a shield. */
    public static final int DEFAULT_MAX_SHIELD_CHARGES = 3;

    /** Default longest duration of a timed boost, in minutes. */
    public static final int DEFAULT_MAX_BOOST_DURATION_MINUTES = 1440;

    /** Default highest number of covered attempts of a boost. */
    public static final int DEFAULT_MAX_BOOST_ATTEMPTS = 3;

    /** Default largest agent request body, in bytes. */
    public static final int DEFAULT_MAX_BODY_BYTES = 65_536;

    /** Upper bound of any configured coin limit, the services' own maximum. */
    private static final int SERVICE_MAX_COINS = CourseCatalogOfferEntity.MAX_COIN_PRICE;

    /** Upper bound of the configured body size: the size every agent guard buffers. */
    private static final int GUARD_MAX_BODY_BYTES = 1_048_576;

    /** Item types an agent may use; the never-allowed ones are dropped. */
    @NotNull
    private Set<ItemType> allowedItemTypes = new LinkedHashSet<>(
            EnumSet.of(ItemType.SHIELD, ItemType.LIFE, ItemType.BOOST_XP));

    /** Highest coin price of an offer or a chest, and highest auction base. */
    @Min(1)
    @Max(SERVICE_MAX_COINS)
    private int maxCoinPrice = DEFAULT_MAX_COIN_PRICE;

    /** Highest stock of an offer. */
    @Min(1)
    @Max(CourseCatalogOfferEntity.MAX_TOTAL_STOCK)
    private int maxTotalStock = DEFAULT_MAX_TOTAL_STOCK;

    /** Longest name or title. */
    @Min(1)
    @Max(CatalogOfferLimits.MAX_NAME_LENGTH)
    private int maxNameLength = DEFAULT_MAX_NAME_LENGTH;

    /** Longest description. */
    @Min(1)
    @Max(CourseCatalogOfferEntity.DESCRIPTION_LENGTH)
    private int maxDescriptionLength = DEFAULT_MAX_DESCRIPTION_LENGTH;

    /** Largest number of prizes in a chest. */
    @Min(1)
    @Max(ChestLimits.MAX_PRIZES)
    private int maxChestPrizes = DEFAULT_MAX_CHEST_PRIZES;

    /** Highest number of chests a student may buy per period. */
    @Min(1)
    private int maxChestPurchasesPerStudent = DEFAULT_MAX_CHEST_PURCHASES_PER_STUDENT;

    /** Highest target of a collective goal. */
    @Min(1)
    @Max(SERVICE_MAX_COINS)
    private int maxGoalTarget = DEFAULT_MAX_GOAL_TARGET;

    /** Highest minimum, fixed or per-student amount of a goal. */
    @Min(1)
    @Max(SERVICE_MAX_COINS)
    private int maxGoalContribution = DEFAULT_MAX_GOAL_CONTRIBUTION;

    /** Highest minimum increment of a visible auction. */
    @Min(1)
    @Max(SERVICE_MAX_COINS)
    private int maxAuctionIncrement = DEFAULT_MAX_AUCTION_INCREMENT;

    /** Highest boost multiplier. */
    @NotNull
    private BigDecimal maxBoostMultiplier = DEFAULT_MAX_BOOST_MULTIPLIER;

    /** Highest number of lives one life item grants. */
    @Min(1)
    private int maxLivesGranted = DEFAULT_MAX_LIVES_GRANTED;

    /** Highest number of charges of a shield. */
    @Min(1)
    private int maxShieldCharges = DEFAULT_MAX_SHIELD_CHARGES;

    /** Longest duration of a timed boost, in minutes. */
    @Min(1)
    private int maxBoostDurationMinutes = DEFAULT_MAX_BOOST_DURATION_MINUTES;

    /** Highest number of covered attempts of a boost. */
    @Min(1)
    private int maxBoostAttempts = DEFAULT_MAX_BOOST_ATTEMPTS;

    /** Largest agent request body the guard buffers. */
    @Min(1)
    @Max(GUARD_MAX_BODY_BYTES)
    private int maxBodyBytes = DEFAULT_MAX_BODY_BYTES;

    /**
     * Tells whether an agent may use an item type.
     *
     * @param type the item type, may be null
     * @return {@code true} only for a configured type that is never a
     *     money or AI credit item
     */
    public boolean allows(ItemType type) {
        return type != null && !NEVER_ALLOWED.contains(type) && allowedItemTypes.contains(type);
    }
}
