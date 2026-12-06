package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.configs.AiCreditsProperties;
import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestPrizeRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalRewardItemDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.CourseCatalogManageDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CatalogOfferNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.ChestInvalidParametersException;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException;
import ar.edu.utn.frc.tup.p4.exceptions.RewardItemTypeNotAllowedException;
import ar.edu.utn.frc.tup.p4.mappers.OfferConfigurationMapper;
import ar.edu.utn.frc.tup.p4.models.CatalogListQuery;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRewardKind;
import ar.edu.utn.frc.tup.p4.models.enums.ConsumptionRule;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.repositories.BaseTemplateRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.impl.AiCreditsPolicy;
import ar.edu.utn.frc.tup.p4.services.impl.CatalogOfferRules;
import ar.edu.utn.frc.tup.p4.services.impl.ChestCoinPrizePolicy;
import ar.edu.utn.frc.tup.p4.services.impl.ChestPrizeResolver;
import ar.edu.utn.frc.tup.p4.services.impl.ChestXpPrizePolicy;
import ar.edu.utn.frc.tup.p4.services.impl.CohortCutoffResolver;
import ar.edu.utn.frc.tup.p4.services.impl.CourseCatalogManageServiceImpl;
import ar.edu.utn.frc.tup.p4.services.impl.GoalRewardItemResolver;
import ar.edu.utn.frc.tup.p4.services.impl.OfferPublicationEditor;
import ar.edu.utn.frc.tup.p4.services.impl.OfferPublicationPolicy;
import ar.edu.utn.frc.tup.p4.services.impl.TtlBoostPolicy;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;

/**
 * The {@code purpose} filter of the staff management listing
 * (tpi-market#353), run against the real repository on H2: what each use
 * keeps, how it combines with the other filters and paging, and that it
 * agrees offer by offer with the save that use runs.
 */
@DataJpaTest
@ExtendWith(MockitoExtension.class)
class CourseCatalogManagePurposeTest {

    /** Own course: the H2 database is shared with tests that commit offers. */
    private static final String COURSE_ID = "COURSE_MANAGE_PURPOSE";
    private static final String PROFESSOR_ID = "201";
    private static final Set<UserRole> PROFESSOR_ROLES = Set.of(UserRole.PROFESSOR);
    private static final Instant FIXED_INSTANT = Instant.parse("2026-09-22T12:00:00Z");
    private static final ZoneId UTC = ZoneId.of("UTC");
    private static final LocalDateTime FIXED_NOW = LocalDateTime.ofInstant(FIXED_INSTANT, UTC);
    private static final String GOAL_REWARD = "GOAL_REWARD";
    private static final String CHEST_PRIZE = "CHEST_PRIZE";

    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    /** Database id to the id the scenario names. */
    private final Map<Long, Long> scenarioIds = new HashMap<>();
    @Mock
    private BaseTemplateRepository templateRepository;
    @Mock
    private OrderRepository orderRepository;
    @Mock
    private CourseMembershipService courseMembershipService;
    @Mock
    private Clock clock;
    @Mock
    private CourseMarketAvailabilityService courseMarketAvailabilityService;
    @Mock
    private CatalogOfferNoticeService offerNoticeService;
    @Mock
    private CohortCutoffResolver cutoffResolver;

    private CourseCatalogManageServiceImpl service;

    @BeforeEach
    void setUp() {
        lenient().when(clock.instant()).thenReturn(FIXED_INSTANT);
        lenient().when(clock.getZone()).thenReturn(UTC);
        service = service(true, false);
    }

    /**
     * Builds the service with the given flags.
     *
     * @param ttlBoosts value of the TTL boost flag
     * @param aiCreditChestPrizes AI credits enabled, also for chests
     * @return the service over the H2 repository
     */
    private CourseCatalogManageServiceImpl service(boolean ttlBoosts, boolean aiCreditChestPrizes) {
        return new CourseCatalogManageServiceImpl(offerRepository,
                new CatalogOfferRules(templateRepository, orderRepository), courseMembershipService,
                new OfferConfigurationMapper(), clock, courseMarketAvailabilityService, offerNoticeService,
                new TtlBoostPolicy(ttlBoosts),
                new OfferPublicationEditor(new OfferPublicationPolicy(clock), cutoffResolver,
                        new TtlBoostPolicy(ttlBoosts), clock),
                aiCreditsPolicy(aiCreditChestPrizes), null,
                new TransactionTemplate(mock(PlatformTransactionManager.class)), null);
    }

    private static AiCreditsPolicy aiCreditsPolicy(boolean chestPrizes) {
        AiCreditsProperties properties = new AiCreditsProperties();
        properties.setEnabled(chestPrizes);
        properties.getChests().setEnabled(chestPrizes);
        return new AiCreditsPolicy(properties);
    }

    @Test
    @DisplayName("CHEST_PRIZE deja ofertas completas pausadas, vencidas y agotadas; con los flags apagados, ni TTL ni IA")
    void chestPrizeKeepsCompleteOffersInEveryStateAndStock() {
        CourseCatalogOfferEntity pausedShield = complete("Escudo pausado", ItemType.SHIELD, null);
        pausedShield.setActive(false);
        save(1L, pausedShield);
        CourseCatalogOfferEntity soldOutLife = complete("Vida agotada", ItemType.LIFE, null);
        soldOutLife.setTotalStock(5);
        soldOutLife.setAvailableStock(0);
        save(2L, soldOutLife);
        CourseCatalogOfferEntity expiredBoost = complete("Elixir vencido", ItemType.BOOST_XP, BoostMode.PER_EXAM);
        expiredBoost.setPublicationExpiredAt(FIXED_NOW.minusDays(1));
        save(3L, expiredBoost);
        save(4L, complete("Elixir por tiempo", ItemType.BOOST_COINS, BoostMode.TTL));
        save(5L, complete("Créditos IA", ItemType.AI_CREDITS, null));
        CourseCatalogOfferEntity noRule = complete("Elixir sin regla", ItemType.BOOST_XP, BoostMode.PER_EXAM);
        noRule.setConsumptionRule(null);
        save(6L, noRule);
        CourseCatalogOfferEntity aiWithoutPool = complete("Créditos sin pool", ItemType.AI_CREDITS, null);
        aiWithoutPool.setCapacityPoolId(null);
        save(7L, aiWithoutPool);
        CourseCatalogOfferEntity legacy = complete("Escudo legacy", ItemType.SHIELD, null);
        legacy.setActive(false);
        legacy.setDeleted(true);
        save(8L, legacy);

        service = service(false, false);
        PageResponseDto<CourseCatalogManageDto> flagsOff = list(query(null, null, null, CHEST_PRIZE, 0, 20));
        service = service(true, true);
        PageResponseDto<CourseCatalogManageDto> flagsOn = list(query(null, null, null, CHEST_PRIZE, 0, 20));

        assertEquals(Set.of(1L, 2L, 3L), Set.copyOf(ids(flagsOff)));
        assertEquals(3, flagsOff.page().totalElements());
        assertEquals(Set.of(1L, 2L, 3L, 4L, 5L), Set.copyOf(ids(flagsOn)));
        assertEquals(List.of(3L), ids(list(query(null, "EXPIRED", null, CHEST_PRIZE, 0, 20))));
    }

    @ParameterizedTest(name = "ttl={0}, ai={1}")
    @CsvSource({"false,false", "true,false", "false,true", "true,true"})
    @DisplayName("Paridad: CHEST_PRIZE lista exactamente las ofertas que el cofre acepta como premio")
    void chestPrizeListingMatchesTheChestSave(boolean ttlBoosts, boolean aiCreditChestPrizes) {
        Set<Long> all = new HashSet<>(saveMatrix());
        all.addAll(saveIncompleteOffers());
        service = service(ttlBoosts, aiCreditChestPrizes);
        ChestPrizeResolver resolver = new ChestPrizeResolver(offerRepository, new TtlBoostPolicy(ttlBoosts),
                new ChestCoinPrizePolicy(false), new ChestXpPrizePolicy(false), aiCreditsPolicy(aiCreditChestPrizes));

        Set<Long> listed = Set.copyOf(listAll(CHEST_PRIZE));
        Set<Long> accepted = new HashSet<>();
        for (Long id : all) {
            try {
                resolver.resolve(TestOrganizations.ORG_A, COURSE_ID,
                        List.of(new ChestPrizeRequestDto(ChestRewardKind.ITEM, id, null, null)));
                accepted.add(id);
            } catch (ChestInvalidParametersException rejected) {
                // Not a chest prize: the listing must leave it out too.
            }
        }

        assertFalse(accepted.isEmpty());
        assertEquals(accepted, listed);
    }

    @Test
    @DisplayName("GOAL_REWARD deja escudos y boosts por examen en cualquier estado, nunca legacy borradas")
    void goalRewardKeepsShieldsAndPerExamBoostsInEveryState() {
        save(1L, complete("Escudo activo", ItemType.SHIELD, null));
        CourseCatalogOfferEntity pausedBoost = complete("Elixir por examen", ItemType.BOOST_XP, BoostMode.PER_EXAM);
        pausedBoost.setActive(false);
        save(2L, pausedBoost);
        CourseCatalogOfferEntity expiredCoins = complete("Monedas por examen", ItemType.BOOST_COINS, BoostMode.PER_EXAM);
        expiredCoins.setPublicationExpiredAt(FIXED_NOW.minusDays(1));
        save(3L, expiredCoins);
        save(4L, complete("Elixir por tiempo", ItemType.BOOST_XP, BoostMode.TTL));
        save(5L, complete("Árbol de vida", ItemType.LIFE, null));
        save(6L, complete("Créditos IA", ItemType.AI_CREDITS, null));
        CourseCatalogOfferEntity legacy = complete("Escudo legacy", ItemType.SHIELD, null);
        legacy.setActive(false);
        legacy.setDeleted(true);
        save(7L, legacy);

        PageResponseDto<CourseCatalogManageDto> page = list(query(null, null, null, GOAL_REWARD, 0, 20));

        assertEquals(List.of(1L, 2L, 3L), ids(page));
        assertEquals(3, page.page().totalElements());
        assertEquals(7, list(query(null, null, null, null, 0, 20)).page().totalElements());
    }

    @Test
    @DisplayName("purpose se combina con item_type, status, q y el paginado, y los totales cuentan solo lo elegible")
    void purposeCombinesWithTheOtherFiltersAndPaging() {
        save(1L, complete("Escudo grande", ItemType.SHIELD, null));
        save(2L, complete("Escudo chico", ItemType.SHIELD, null));
        CourseCatalogOfferEntity pausedShield = complete("Escudo pausado", ItemType.SHIELD, null);
        pausedShield.setActive(false);
        save(3L, pausedShield);
        save(4L, complete("Elixir por examen", ItemType.BOOST_XP, BoostMode.PER_EXAM));
        save(5L, complete("Escudo de vida", ItemType.LIFE, null));

        PageResponseDto<CourseCatalogManageDto> first = list(query(null, null, "escudo", GOAL_REWARD, 0, 2));
        PageResponseDto<CourseCatalogManageDto> second = list(query(null, null, "escudo", GOAL_REWARD, 1, 2));

        assertEquals(3, first.page().totalElements());
        assertEquals(2, first.page().totalPages());
        assertEquals(Set.of(1L, 2L), Set.copyOf(ids(first)));
        assertEquals(List.of(3L), ids(second));
        assertEquals(List.of(3L), ids(list(query(null, "INACTIVE", null, GOAL_REWARD, 0, 20))));
        assertEquals(List.of(4L), ids(list(query(ItemType.BOOST_XP, null, null, GOAL_REWARD, 0, 20))));
        assertEquals(List.of(), ids(list(query(ItemType.LIFE, null, null, GOAL_REWARD, 0, 20))));
    }

    @Test
    @DisplayName("El listado legacy sin page ni size también respeta purpose")
    void legacyListingHonoursPurpose() {
        save(1L, complete("Escudo", ItemType.SHIELD, null));
        save(2L, complete("Árbol de vida", ItemType.LIFE, null));

        CatalogListQuery legacy = query(null, null, null, GOAL_REWARD, 0, 20).legacy(null);

        assertFalse(legacy.paged());
        assertEquals(List.of(1L), ids(list(legacy)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"BOGUS", "goal_reward", "AUCTION_LOT"})
    @DisplayName("Un purpose desconocido responde 400 sobre el campo purpose")
    void unknownPurposeIsRejected(String purpose) {
        assertEquals("purpose", assertThrows(InvalidRequestException.class,
                () -> list(query(null, null, null, purpose, 0, 20))).getField());
    }

    @Test
    @DisplayName("Paridad: GOAL_REWARD lista exactamente las ofertas que la meta acepta como recompensa")
    void goalRewardListingMatchesTheGoalSave() {
        Set<Long> all = saveMatrix();
        GoalRewardItemResolver resolver = new GoalRewardItemResolver(offerRepository, templateRepository,
                new ObjectMapper());

        Set<Long> listed = Set.copyOf(listAll(GOAL_REWARD));
        Set<Long> accepted = new HashSet<>();
        for (Long id : all) {
            try {
                resolver.resolve(TestOrganizations.ORG_A, COURSE_ID, GoalRewardItemDto.builder().sourceOfferId(id).build());
                accepted.add(id);
            } catch (CatalogOfferNotFoundException | RewardItemTypeNotAllowedException rejected) {
                // Not a goal reward: the listing must leave it out too.
            }
        }

        assertFalse(accepted.isEmpty());
        assertEquals(accepted, listed);
    }

    /**
     * Saves every item type with every boost mode (none included), active,
     * paused and expired, and legacy deleted. A robot skin gets a single
     * active offer: the course holds one seeded offer per skin
     * ({@code uk_offers_robot_skin_per_course}, V60) that cannot be paused,
     * expired, boosted or published twice.
     *
     * @return database ids of the saved offers
     */
    private Set<Long> saveMatrix() {
        Set<Long> ids = new HashSet<>();
        BoostMode[] modes = {null, BoostMode.PER_EXAM, BoostMode.TTL};
        for (ItemType type : ItemType.values()) {
            if (type == ItemType.ROBOT_SKIN) {
                ids.add(offerRepository.save(complete(type.name(), type, null)).getId());
                continue;
            }
            for (BoostMode mode : modes) {
                CourseCatalogOfferEntity active = complete(type + " " + mode, type, mode);
                CourseCatalogOfferEntity paused = complete(type + " " + mode + " pausada", type, mode);
                paused.setActive(false);
                CourseCatalogOfferEntity expired = complete(type + " " + mode + " vencida", type, mode);
                expired.setPublicationExpiredAt(FIXED_NOW.minusDays(1));
                CourseCatalogOfferEntity legacy = complete(type + " " + mode + " legacy", type, mode);
                legacy.setActive(false);
                legacy.setDeleted(true);
                for (CourseCatalogOfferEntity offer : List.of(active, paused, expired, legacy)) {
                    ids.add(offerRepository.save(offer).getId());
                }
            }
        }
        return ids;
    }

    /**
     * Saves, for each item type, offers that lack one value their delivery
     * needs, plus offers with a blank template or name. Only rows the Flyway
     * schema accepts, so the PostgreSQL subclass runs the same matrix.
     *
     * @return database ids of the saved offers
     */
    private Set<Long> saveIncompleteOffers() {
        List<CourseCatalogOfferEntity> offers = new ArrayList<>();
        offers.add(incomplete(ItemType.SHIELD, null, offer -> offer.setCharges(null)));
        offers.add(incomplete(ItemType.SHIELD, null, offer -> offer.setCharges(0)));
        offers.add(incomplete(ItemType.SHIELD, null, offer -> offer.setApplicableChallenges(null)));
        offers.add(incomplete(ItemType.SHIELD, null, offer -> offer.setTemplateId(" ")));
        offers.add(incomplete(ItemType.SHIELD, null, offer -> offer.setCustomName(" ")));
        offers.add(incomplete(ItemType.LIFE, null, offer -> offer.setLivesGranted(null)));
        offers.add(incomplete(ItemType.LIFE, null, offer -> offer.setLivesGranted(0)));
        // An AI credits offer without quantity cannot exist: chk_offer_credits_quantity (V36) forbids it.
        offers.add(incomplete(ItemType.AI_CREDITS, null, offer -> offer.setCapacityPoolId(null)));
        for (ItemType boost : List.of(ItemType.BOOST_XP, ItemType.BOOST_COINS)) {
            for (BoostMode mode : BoostMode.values()) {
                offers.add(incomplete(boost, mode, offer -> offer.setMultiplier(null)));
                offers.add(incomplete(boost, mode, offer -> offer.setTemplateId("")));
            }
            offers.add(incomplete(boost, BoostMode.PER_EXAM, offer -> offer.setAttempts(null)));
            offers.add(incomplete(boost, BoostMode.PER_EXAM, offer -> offer.setAttempts(0)));
            offers.add(incomplete(boost, BoostMode.PER_EXAM, offer -> offer.setConsumptionRule(null)));
            offers.add(incomplete(boost, BoostMode.TTL, offer -> offer.setDurationMinutes(null)));
            offers.add(incomplete(boost, BoostMode.TTL, offer -> offer.setDurationMinutes(0)));
        }
        Set<Long> ids = new HashSet<>();
        for (CourseCatalogOfferEntity offer : offers) {
            ids.add(offerRepository.save(offer).getId());
        }
        return ids;
    }

    private static CourseCatalogOfferEntity incomplete(ItemType type, BoostMode mode,
                                                       Consumer<CourseCatalogOfferEntity> gap) {
        CourseCatalogOfferEntity offer = complete("Incompleta " + type + " " + mode, type, mode);
        gap.accept(offer);
        return offer;
    }

    private List<Long> listAll(String purpose) {
        return list(query(null, null, null, purpose, 0, 20).legacy(null)).content().stream()
                .map(CourseCatalogManageDto::getId).collect(Collectors.toList());
    }

    private static CatalogListQuery query(ItemType itemType, String status, String search, String purpose,
                                          int page, int size) {
        return new CatalogListQuery(itemType, search, null, status, purpose, null, page, size, true);
    }

    private PageResponseDto<CourseCatalogManageDto> list(CatalogListQuery query) {
        return service.getCourseCatalogForManagement(TestOrganizations.ORG_A, COURSE_ID, query, PROFESSOR_ID,
                PROFESSOR_ROLES);
    }

    private List<Long> ids(PageResponseDto<CourseCatalogManageDto> page) {
        return page.content().stream().map(offer -> scenarioIds.get(offer.getId())).toList();
    }

    private void save(Long scenarioId, CourseCatalogOfferEntity offer) {
        scenarioIds.put(offerRepository.save(offer).getId(), scenarioId);
    }

    /**
     * An offer whose configuration is complete for its delivery, so only the
     * type, the mode and the state decide whether a use accepts it.
     *
     * @param name offer name
     * @param type item type
     * @param mode boost mode, kept only on boosts
     * @return the unsaved offer
     */
    private static CourseCatalogOfferEntity complete(String name, ItemType type, BoostMode mode) {
        boolean boost = type == ItemType.BOOST_XP || type == ItemType.BOOST_COINS;
        CourseCatalogOfferEntity.CourseCatalogOfferEntityBuilder offer = CourseCatalogOfferEntity.builder()
                .organizationId(TestOrganizations.ORG_A).courseId(COURSE_ID).templateId("tpl-" + type)
                .itemType(type).customName(name).customDescription("Oferta de prueba").coinPrice(100)
                .unitsSold(0).active(true).deleted(false).createdAt(FIXED_NOW).updatedAt(FIXED_NOW);
        switch (type) {
            case SHIELD -> offer.charges(2).applicableChallenges(ChallengeApplicability.ALL).usableInExams(true);
            case LIFE -> offer.livesGranted(1);
            case AI_CREDITS -> offer.creditsQuantity(100).capacityPoolId(UUID.randomUUID());
            default -> {
            }
        }
        if (boost) {
            offer.multiplier(new BigDecimal("1.5")).boostMode(mode)
                    .applicableChallenges(ChallengeApplicability.ALL).usableInExams(true);
            if (mode == BoostMode.TTL) {
                offer.durationMinutes(60);
            } else {
                offer.attempts(3).consumptionRule(ConsumptionRule.ALWAYS_CONSUME);
            }
        }
        return offer.build();
    }
}
