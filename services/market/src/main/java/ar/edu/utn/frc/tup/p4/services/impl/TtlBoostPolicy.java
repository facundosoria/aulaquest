package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CatalogValidationException;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.MarketException;
import ar.edu.utn.frc.tup.p4.exceptions.TtlBoostUnavailableException;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Objects;

/**
 * Gate for boosts in {@code TTL} mode (US-7697 T01). Accounting cannot
 * consume a TTL boost yet (G12-HU88), so while
 * {@code market.offers.ttl-boost.enabled} is off, a TTL boost can be
 * neither published, reactivated nor bought, nor auctioned (tpi-market#254).
 * Shields, lives and
 * {@code PER_EXAM} boosts are never affected.
 */
@Component
public class TtlBoostPolicy {

    /**
     * Field reported on a rejected publication or reactivation.
     */
    private static final String BOOST_MODE_FIELD = "configuration.boost_mode";

    /**
     * Field reported on a rejected auction lot.
     */
    private static final String AUCTION_BOOST_MODE_FIELD = "lot.configuration.boost_mode";

    /**
     * Whether TTL boosts are enabled.
     */
    private final boolean enabled;

    /**
     * Constructs the policy.
     *
     * @param ttlBoostEnabled value of {@code market.offers.ttl-boost.enabled}
     */
    public TtlBoostPolicy(@Value("${market.offers.ttl-boost.enabled}") boolean ttlBoostEnabled) {
        this.enabled = ttlBoostEnabled;
    }

    /**
     * Tells whether TTL boosts are enabled, for filters that run in the
     * database and cannot call {@link #allows} per offer (tpi-market#353).
     *
     * @return the value of {@code market.offers.ttl-boost.enabled}
     */
    public boolean isEnabled() {
        return enabled;
    }

    /**
     * Rejects publishing or reactivating a TTL boost while the flag is off.
     *
     * @param itemType offer item type
     * @param boostMode offer boost mode, or {@code null} when not a boost
     * @throws CatalogValidationException on {@code configuration.boost_mode}
     */
    public void requirePublishable(ItemType itemType, BoostMode boostMode) {
        if (isBlocked(itemType, boostMode)) {
            throw new CatalogValidationException(BOOST_MODE_FIELD,
                    "Los boosts por tiempo (TTL) todavía no están disponibles; use el modo por examen (PER_EXAM).",
                    MarketErrorCode.VALIDATION_INVALID_VALUE,
                    MarketException.params("allowed", List.of(BoostMode.PER_EXAM.name())));
        }
    }

    /**
     * Rejects a TTL boost as the lot of an auction while the flag is off
     * (tpi-market#254): the winner is charged before the item is credited, so
     * an item Accounting cannot credit leaves the auction in
     * {@code FAILED_SETTLEMENT} with the coins already spent.
     *
     * @param itemType lot item type
     * @param boostMode lot boost mode, or {@code null} when not a boost
     * @throws InvalidRequestException on {@code lot.configuration.boost_mode}
     */
    public void requireAuctionable(ItemType itemType, BoostMode boostMode) {
        if (isBlocked(itemType, boostMode)) {
            throw new InvalidRequestException(AUCTION_BOOST_MODE_FIELD,
                    "Los boosts por tiempo (TTL) todavía no pueden subastarse; use el modo por examen (PER_EXAM).",
                    MarketErrorCode.VALIDATION_INVALID_VALUE,
                    MarketException.params("allowed", List.of(BoostMode.PER_EXAM.name())));
        }
    }

    /**
     * Rejects buying a TTL boost while the flag is off.
     *
     * @param offer the offer being bought
     * @throws TtlBoostUnavailableException when the offer is a blocked TTL boost
     */
    public void requirePurchasable(CourseCatalogOfferEntity offer) {
        if (isBlocked(offer.getItemType(), offer.getBoostMode())) {
            throw new TtlBoostUnavailableException(offer.getId());
        }
    }

    /**
     * Rejects buying a chest while the flag is off and any of its prizes is
     * a TTL boost (US-12004 T04), before drawing, so the answer never
     * depends on luck. Coins and XP prizes have no copy and are never a boost.
     *
     * @param chestId the chest being bought
     * @param prizes its non-deleted prizes
     * @throws TtlBoostUnavailableException when a prize is a blocked TTL boost
     */
    public void requireChestPurchasable(Long chestId, List<ChestRewardEntity> prizes) {
        boolean blocked = prizes.stream().map(ChestRewardEntity::getItemSnapshot).filter(Objects::nonNull)
                .anyMatch(copy -> isBlocked(copy.getItemType(), copy.getBoostMode()));
        if (blocked) {
            throw TtlBoostUnavailableException.forChest(chestId);
        }
    }

    /**
     * Tells whether an item can be offered while the flag is in its current
     * state: everything but a TTL boost with the flag off (US-12004 T04, for
     * the prizes of a chest).
     *
     * @param itemType item type
     * @param boostMode boost mode, or {@code null} when not a boost
     * @return {@code false} for a TTL boost while the flag is off
     */
    public boolean allows(ItemType itemType, BoostMode boostMode) {
        return !isBlocked(itemType, boostMode);
    }

    /**
     * Tells whether the flag blocks this item.
     *
     * @param itemType offer item type
     * @param boostMode offer boost mode
     * @return {@code true} for a TTL boost while the flag is off
     */
    private boolean isBlocked(ItemType itemType, BoostMode boostMode) {
        boolean boost = itemType == ItemType.BOOST_XP || itemType == ItemType.BOOST_COINS;
        return !enabled && boost && boostMode == BoostMode.TTL;
    }
}
