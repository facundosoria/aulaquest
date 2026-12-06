package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.configs.AiCreditsProperties;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestPrizeRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestWarningDto;
import ar.edu.utn.frc.tup.p4.dtos.common.FieldErrorApi;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.exceptions.ChestInvalidParametersException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.models.chests.ChestPrizeResolution;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRewardKind;
import ar.edu.utn.frc.tup.p4.models.enums.ChestWarningCode;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Builds the prizes of a chest from the course offers (US-12002 CA3,
 * DEC-032): each prize keeps a frozen copy of the offer configuration and its
 * price at copy time. Offers are only read, so no stock is consumed.
 *
 * <p>Inactive or expired offers can be copied; deleted ones, offers of
 * other courses and TTL boosts while their flag is off cannot. Every
 * invalid prize is reported at once, and a sold-out offer is copied with a
 * warning that never blocks.</p>
 *
 * <p>A coins prize copies no offer: it is built from its amount, and only
 * while {@link ChestCoinPrizePolicy} allows it (DEC-035 H6). An XP prize is
 * built the same way from its amount while {@link ChestXpPrizePolicy} allows
 * it, with no value in coins (DEC-031, DEC-033).</p>
 */
@Component
public class ChestPrizeResolver {

    /** Message for an offer that is missing, deleted or of another course. */
    public static final String MSG_OFFER_NOT_FOUND = "La oferta no existe en este curso.";

    /** Message for an offer whose configuration cannot be delivered. */
    public static final String MSG_OFFER_INCOMPLETE =
            "La oferta no tiene una configuración completa para entregarse como premio.";

    /** Warning for a prize whose source offer is sold out. */
    public static final String MSG_OFFER_SOLD_OUT =
            "La oferta está agotada: el cofre la sigue entregando sin descontar stock.";

    /** Message for a coins prize while coins prizes are not available (DEC-035 H6). */
    public static final String MSG_COINS_UNAVAILABLE = "Los premios de monedas todavía no están disponibles.";

    /** Message for an XP prize while XP prizes are not available (DEC-033, DEC-035 H6). */
    public static final String MSG_XP_UNAVAILABLE = "Los premios de XP todavía no están disponibles.";

    /**
     * Message for an AI credits offer while AI credits are not available
     * as chest prizes.
     */
    public static final String MSG_AI_CREDITS_UNAVAILABLE = "Los créditos de IA todavía no están disponibles.";

    /** Message for a TTL boost while TTL boosts are not available (US-12004 T04). */
    public static final String MSG_TTL_BOOST_UNAVAILABLE =
            "Los boosts por tiempo (TTL) todavía no están disponibles; use una oferta en modo por examen (PER_EXAM).";

    /** Repository of the course offers. */
    private final CourseCatalogOfferRepository offerRepository;

    /** Rejects a TTL boost prize while its flag is off, as the catalog does. */
    private final TtlBoostPolicy ttlBoostPolicy;

    /** Rejects a coins prize while its flag is off (DEC-035 H6). */
    private final ChestCoinPrizePolicy coinPrizePolicy;

    /** Rejects an XP prize while its flag is off (DEC-035 H6). */
    private final ChestXpPrizePolicy xpPrizePolicy;

    /** Rejects an AI credits prize while its flag is off (ai-credits-market T5). */
    private final AiCreditsPolicy aiCreditsPolicy;

    /**
     * Primary constructor injecting repositories and policies.
     * When {@code aiPolicy} is absent (e.g. in test slices),
     * defaults to disabled AI credits policy.
     *
     * @param offerRepo repository of course offers
     * @param ttlPolicy TTL boost policy
     * @param coinPolicy coins prize policy
     * @param xpPolicy XP prize policy
     * @param aiPolicy AI credits policy
     */
    @Autowired
    public ChestPrizeResolver(CourseCatalogOfferRepository offerRepo,
                              TtlBoostPolicy ttlPolicy,
                              ChestCoinPrizePolicy coinPolicy,
                              ChestXpPrizePolicy xpPolicy,
                              @org.springframework.lang.Nullable AiCreditsPolicy aiPolicy) {
        this.offerRepository = offerRepo;
        this.ttlBoostPolicy = ttlPolicy;
        this.coinPrizePolicy = coinPolicy;
        this.xpPrizePolicy = xpPolicy;
        this.aiCreditsPolicy = aiPolicy != null ? aiPolicy : new AiCreditsPolicy(new AiCreditsProperties());
    }

    /**
     * Backward-compatible constructor for tests without AI credits nor XP
     * prizes: both stay disabled.
     *
     * @param offerRepo repository of course offers
     * @param ttlPolicy TTL boost policy
     * @param coinPolicy coins prize policy
     */
    public ChestPrizeResolver(CourseCatalogOfferRepository offerRepo,
                              TtlBoostPolicy ttlPolicy,
                              ChestCoinPrizePolicy coinPolicy) {
        this(offerRepo, ttlPolicy, coinPolicy, new ChestXpPrizePolicy(false), null);
    }

    /**
     * Copies the offer of each requested item prize and builds each coins
     * and XP prize, in request order, without saving the prizes nor touching
     * the offers.
     *
     * @param organizationId organization that owns the chest and the offers
     * @param courseId course cohort that owns the chest and the offers
     * @param prizes prizes already validated by {@link ChestRules#validate}:
     *               every one is an item with a source offer, or coins or
     *               XP with an amount
     * @return unsaved prizes, one per request entry, with position, requested
     *         rarity (possibly empty, never for XP), value (none for XP) and,
     *         for an item, source offer and copy, plus the sold-out warnings
     * @throws ChestInvalidParametersException with every prize whose offer
     *         cannot be copied, and every coins or XP prize while they are
     *         disabled
     * @throws IllegalStateException when a prize is neither an item with an
     *         offer nor coins or XP with an amount
     */
    public ChestPrizeResolution resolve(UUID organizationId, String courseId, List<ChestPrizeRequestDto> prizes) {
        Map<Long, CourseCatalogOfferEntity> offers = offersOf(organizationId, courseId, prizes);
        List<ChestRewardEntity> resolved = new ArrayList<>(prizes.size());
        List<FieldErrorApi> errors = new ArrayList<>();
        List<ChestWarningDto> warnings = new ArrayList<>();
        for (int index = 0; index < prizes.size(); index++) {
            ChestPrizeRequestDto prize = prizes.get(index);
            if (prize.rewardKind() != ChestRewardKind.ITEM) {
                resolveAmountPrize(organizationId, index, prize, resolved, errors);
                continue;
            }
            String field = "prizes[" + index + "].source_offer_id";
            CourseCatalogOfferEntity offer = offers.get(prize.sourceOfferId());
            Optional<String> rejection = rejectionOf(offer);
            if (rejection.isPresent()) {
                errors.add(FieldErrorApi.of(field, rejection.get(), MarketErrorCode.VALIDATION_INVALID_VALUE));
                continue;
            }
            AuctionItemSnapshot copy = AuctionItemSnapshot.fromOffer(offer);
            if (isSoldOut(offer)) {
                warnings.add(new ChestWarningDto(ChestWarningCode.OFFER_SOLD_OUT, MSG_OFFER_SOLD_OUT, index, null));
            }
            resolved.add(ChestRewardEntity.builder().organizationId(organizationId)
                    .rewardKind(ChestRewardKind.ITEM).position(index)
                    .rarity(prize.rarity()).sourceOfferId(offer.getId()).itemValue(offer.getCoinPrice())
                    .itemSnapshot(copy).build());
        }
        if (!errors.isEmpty()) {
            throw new ChestInvalidParametersException(errors);
        }
        return new ChestPrizeResolution(resolved, warnings);
    }

    /**
     * Builds a coins or XP prize from its amount while its flag allows it,
     * or reports it on its kind (DEC-035 H6).
     *
     * @param organizationId organization that owns the chest
     * @param index position of the prize in the request
     * @param prize requested coins or XP prize
     * @param resolved prizes built so far, where the new one is added
     * @param errors violations so far, where a disabled kind is added
     */
    private void resolveAmountPrize(UUID organizationId, int index, ChestPrizeRequestDto prize,
                                    List<ChestRewardEntity> resolved, List<FieldErrorApi> errors) {
        boolean coins = prize.rewardKind() == ChestRewardKind.COINS;
        boolean allowed = coins ? coinPrizePolicy.allowsCoinPrizes() : xpPrizePolicy.allowsXpPrizes();
        if (allowed) {
            resolved.add(coins ? coinsPrize(organizationId, index, prize) : xpPrize(organizationId, index, prize));
        } else {
            errors.add(FieldErrorApi.of("prizes[" + index + "].reward_kind",
                    coins ? MSG_COINS_UNAVAILABLE : MSG_XP_UNAVAILABLE, MarketErrorCode.VALIDATION_INVALID_VALUE));
        }
    }

    /**
     * Loads, in one query, the course offers the item prizes copy.
     *
     * @param organizationId organization that owns the chest and the offers
     * @param courseId course cohort that owns the chest and the offers
     * @param prizes prizes already validated by {@link ChestRules#validate}
     * @return the offers found, by id; empty when no prize is an item
     * @throws IllegalStateException when a prize is neither an item with an
     *         offer nor coins or XP with an amount
     */
    private Map<Long, CourseCatalogOfferEntity> offersOf(UUID organizationId, String courseId,
                                                         List<ChestPrizeRequestDto> prizes) {
        Set<Long> ids = new LinkedHashSet<>();
        for (ChestPrizeRequestDto prize : prizes) {
            boolean item = prize.rewardKind() == ChestRewardKind.ITEM && prize.sourceOfferId() != null;
            boolean coins = prize.rewardKind() == ChestRewardKind.COINS && prize.coinAmount() != null
                    && prize.sourceOfferId() == null;
            boolean xp = prize.rewardKind() == ChestRewardKind.XP && prize.xpAmount() != null
                    && prize.rarity() != null && prize.sourceOfferId() == null;
            if (!item && !coins && !xp) {
                throw new IllegalStateException("Every prize must be an item with a source offer, or coins or XP "
                        + "with an amount; run ChestRules.validate first");
            }
            if (item) {
                ids.add(prize.sourceOfferId());
            }
        }
        if (ids.isEmpty()) {
            return Map.of();
        }
        return offerRepository.findByOrganizationIdAndIdInAndCourseId(organizationId, ids, courseId).stream()
                .collect(Collectors.toMap(CourseCatalogOfferEntity::getId, Function.identity()));
    }

    /**
     * Builds a coins prize: no offer nor copy, and the amount as its value,
     * so the suggested rarity and the warnings treat it as an offer of that
     * price (DEC-031).
     *
     * @param organizationId organization that owns the chest
     * @param index position of the prize in the request
     * @param prize requested coins prize
     * @return the unsaved prize
     */
    private static ChestRewardEntity coinsPrize(UUID organizationId, int index, ChestPrizeRequestDto prize) {
        return ChestRewardEntity.builder().organizationId(organizationId)
                .rewardKind(ChestRewardKind.COINS).position(index).rarity(prize.rarity())
                .coinAmount(prize.coinAmount()).itemValue(prize.coinAmount())
                .build();
    }

    /**
     * Builds an XP prize: no offer nor copy, and no value in coins, since
     * DEC-031 rejects a fixed exchange rate between XP and coins. Its rarity
     * is always the professor's.
     *
     * @param organizationId organization that owns the chest
     * @param index position of the prize in the request
     * @param prize requested XP prize, with its rarity
     * @return the unsaved prize
     */
    private static ChestRewardEntity xpPrize(UUID organizationId, int index, ChestPrizeRequestDto prize) {
        return ChestRewardEntity.builder().organizationId(organizationId)
                .rewardKind(ChestRewardKind.XP).position(index).rarity(prize.rarity())
                .xpAmount(prize.xpAmount())
                .build();
    }

    /**
     * Why an offer cannot be a prize: missing, deleted or of another course;
     * incomplete for its delivery; or a TTL boost while its flag is off.
     * The {@code CHEST_PRIZE} filter of the management listing
     * ({@link ar.edu.utn.frc.tup.p4.repositories.OfferPurposeSpecification})
     * is the SQL form of this rule; a parity test keeps them in step.
     *
     * @param offer the offer of the course, or {@code null} when not found
     * @return the message for the prize, or empty when it can be copied
     */
    private Optional<String> rejectionOf(CourseCatalogOfferEntity offer) {
        if (offer == null || Boolean.TRUE.equals(offer.getDeleted())) {
            return Optional.of(MSG_OFFER_NOT_FOUND);
        }
        AuctionItemSnapshot copy = AuctionItemSnapshot.fromOffer(offer);
        if (copy.getItemType() == ItemType.AI_CREDITS) {
            if (!aiCreditsPolicy.isEnabled()) {
                return Optional.of(MSG_AI_CREDITS_UNAVAILABLE);
            }
            if (!aiCreditsPolicy.isChestsEnabled()) {
                return Optional.of(AiCreditsPolicy.MSG_AI_CREDITS_CHEST_UNAVAILABLE);
            }
            if (offer.getCapacityPoolId() == null) {
                return Optional.of(MSG_OFFER_INCOMPLETE);
            }
        }
        if (!isComplete(copy)) {
            return Optional.of(MSG_OFFER_INCOMPLETE);
        }
        if (!ttlBoostPolicy.allows(copy.getItemType(), copy.getBoostMode())) {
            return Optional.of(MSG_TTL_BOOST_UNAVAILABLE);
        }
        return Optional.empty();
    }

    /**
     * Tells whether an offer has no stock left, with the rule of the direct
     * purchase: an empty available stock means unlimited.
     *
     * @param offer source offer
     * @return whether it is sold out
     */
    private static boolean isSoldOut(CourseCatalogOfferEntity offer) {
        return offer.getAvailableStock() != null && offer.getAvailableStock() <= 0;
    }

    /**
     * Tells whether the copy carries every value its delivery needs, reusing
     * the snapshot check without exposing its auction-specific message.
     *
     * @param copy copied offer configuration
     * @return whether the prize can be delivered from the copy alone
     */
    private static boolean isComplete(AuctionItemSnapshot copy) {
        try {
            copy.requireComplete();
            return true;
        } catch (IllegalStateException incomplete) {
            return false;
        }
    }
}
