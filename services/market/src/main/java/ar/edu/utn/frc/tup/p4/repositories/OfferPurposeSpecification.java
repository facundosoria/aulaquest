package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.CatalogPurpose;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.goals.GoalRewardRules;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.springframework.data.jpa.domain.Specification;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Database filter of the management listing by {@code purpose}
 * (tpi-market#353): keeps only the offers the save of that use would
 * accept, so a staff picker pages and counts selectable offers only. It adds
 * predicates and never orders, so it is ANDed with
 * {@link CatalogOfferSpecification#management}.
 */
public final class OfferPurposeSpecification {

    /** Boost item types, delivered with a multiplier and a mode. */
    private static final Set<ItemType> BOOSTS = EnumSet.of(ItemType.BOOST_XP, ItemType.BOOST_COINS);

    private OfferPurposeSpecification() {
    }

    /**
     * Feature flags a use depends on, read by the caller per request so the
     * filter never reads configuration.
     *
     * @param ttlBoostsEnabled {@code market.offers.ttl-boost.enabled}
     * @param aiCreditChestPrizesEnabled AI credits enabled, also for chests
     */
    public record Flags(boolean ttlBoostsEnabled, boolean aiCreditChestPrizesEnabled) {
    }

    /**
     * Builds the filter of one use. Legacy deleted offers are never
     * selectable: every use rejects them on save.
     *
     * @param purpose use the offers are picked for
     * @param flags current feature flags
     * @return the filter
     */
    public static Specification<CourseCatalogOfferEntity> of(CatalogPurpose purpose, Flags flags) {
        Objects.requireNonNull(purpose, "purpose is required");
        Objects.requireNonNull(flags, "flags are required");
        return (root, query, cb) -> cb.and(notDeleted(root, cb), switch (purpose) {
            case CHEST_PRIZE -> chestPrize(root, cb, flags);
            case GOAL_REWARD -> goalReward(root, cb);
        });
    }

    /**
     * Offers {@code ChestPrizeResolver} copies as an item prize: identity
     * present and a delivery configuration complete for the type, the SQL
     * form of {@code AuctionItemSnapshot#requireComplete}, with the TTL
     * boost and AI credits branches only while their flag is on. Any
     * publication state and stock: the prize keeps a copy (DEC-032).
     *
     * @param root offer root
     * @param cb criteria builder
     * @param flags current feature flags
     * @return the predicate
     */
    private static Predicate chestPrize(Root<CourseCatalogOfferEntity> root, CriteriaBuilder cb, Flags flags) {
        Path<ItemType> itemType = root.get("itemType");
        Path<BoostMode> boostMode = root.get("boostMode");

        List<Predicate> boostModes = new ArrayList<>();
        boostModes.add(cb.and(cb.equal(boostMode, BoostMode.PER_EXAM),
                positive(root.get("attempts"), cb), cb.isNotNull(root.get("consumptionRule"))));
        if (flags.ttlBoostsEnabled()) {
            boostModes.add(cb.and(cb.equal(boostMode, BoostMode.TTL), positive(root.get("durationMinutes"), cb)));
        }

        List<Predicate> deliverable = new ArrayList<>();
        deliverable.add(cb.and(cb.equal(itemType, ItemType.SHIELD),
                positive(root.get("charges"), cb), cb.isNotNull(root.get("applicableChallenges"))));
        deliverable.add(cb.and(cb.equal(itemType, ItemType.LIFE), positive(root.get("livesGranted"), cb)));
        deliverable.add(cb.and(itemType.in(BOOSTS), cb.isNotNull(root.get("multiplier")),
                cb.or(boostModes.toArray(Predicate[]::new))));
        if (flags.aiCreditChestPrizesEnabled()) {
            deliverable.add(cb.and(cb.equal(itemType, ItemType.AI_CREDITS),
                    positive(root.get("creditsQuantity"), cb), cb.isNotNull(root.get("capacityPoolId"))));
        }
        return cb.and(notBlank(root.get("templateId"), cb), notBlank(root.get("customName"), cb),
                cb.or(deliverable.toArray(Predicate[]::new)));
    }

    /**
     * Shields and per-exam boosts, from {@link GoalRewardRules} (D28), in any
     * publication state: a goal keeps a copy of the offer.
     *
     * @param root offer root
     * @param cb criteria builder
     * @return the predicate
     */
    private static Predicate goalReward(Root<CourseCatalogOfferEntity> root, CriteriaBuilder cb) {
        Path<ItemType> itemType = root.get("itemType");
        return cb.or(itemType.in(GoalRewardRules.ANY_MODE_TYPES),
                cb.and(itemType.in(GoalRewardRules.BOOST_TYPES),
                        cb.equal(root.get("boostMode"), GoalRewardRules.BOOST_MODE)));
    }

    /**
     * Not a legacy deleted offer.
     *
     * @param root offer root
     * @param cb criteria builder
     * @return the predicate
     */
    private static Predicate notDeleted(Root<CourseCatalogOfferEntity> root, CriteriaBuilder cb) {
        Path<Boolean> deleted = root.get("deleted");
        return cb.or(cb.isNull(deleted), cb.isFalse(deleted));
    }

    /**
     * A count present and above zero, as {@code AuctionItemSnapshot} checks
     * it, written without relying on SQL null comparisons.
     *
     * @param count count column
     * @param cb criteria builder
     * @return the predicate
     */
    private static Predicate positive(Path<Integer> count, CriteriaBuilder cb) {
        return cb.and(cb.isNotNull(count), cb.gt(count, 0));
    }

    /**
     * A text present and not only spaces.
     *
     * @param text text column
     * @param cb criteria builder
     * @return the predicate
     */
    private static Predicate notBlank(Path<String> text, CriteriaBuilder cb) {
        return cb.and(cb.isNotNull(text), cb.notEqual(cb.trim(text), ""));
    }
}
