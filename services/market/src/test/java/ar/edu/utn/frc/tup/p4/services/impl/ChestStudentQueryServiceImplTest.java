package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.chests.ChestStudentPrizeDto;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestStudentViewDto;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.ChestEntity;
import ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity;
import ar.edu.utn.frc.tup.p4.exceptions.ChestNotFoundException;
import ar.edu.utn.frc.tup.p4.mappers.ChestStudentMapper;
import ar.edu.utn.frc.tup.p4.mappers.OfferConfigurationMapper;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ChestLimitPeriod;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRarity;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRewardKind;
import ar.edu.utn.frc.tup.p4.models.enums.ChestStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ChestRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChestRewardRepository;
import ar.edu.utn.frc.tup.p4.services.ChestPurchaseCounter;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("ChestStudentQueryServiceImpl: published chests with probabilities and quota (US-12003 T02)")
class ChestStudentQueryServiceImplTest {

    private static final UUID ORG = TestOrganizations.ORG_A;
    private static final String COURSE = "cohort-a";
    private static final String STUDENT = "student-1";
    private static final LocalDateTime WEEK_START = LocalDateTime.of(2026, 10, 19, 3, 0);
    private static final LocalDateTime DAY_START = LocalDateTime.of(2026, 10, 23, 3, 0);

    @Mock
    private ChestRepository chestRepository;

    @Mock
    private ChestRewardRepository rewardRepository;

    @Mock
    private ChestPurchaseCounter purchaseCounter;

    @Mock
    private ChestLimitPeriodResolver periodResolver;

    private ChestStudentQueryServiceImpl service;

    private final Logger logger = (Logger) LoggerFactory.getLogger(ChestStudentQueryServiceImpl.class);

    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();

    @BeforeEach
    void setUp() {
        service = new ChestStudentQueryServiceImpl(chestRepository, rewardRepository, new ChestEvaluator(),
                new ChestStudentMapper(new OfferConfigurationMapper()), purchaseCounter, periodResolver);
        logs.start();
        logger.addAppender(logs);
    }

    @AfterEach
    void tearDown() {
        logger.detachAppender(logs);
    }

    @Test
    void list_should_askForThePublishedChestsOfTheCourse_inRepositoryOrder() {
        ChestEntity first = chest(1L, true);
        ChestEntity fifth = chest(5L, true);
        when(chestRepository.findByOrganizationIdAndCourseIdAndStatusAndDeletedFalseOrderByIdAsc(ORG, COURSE,
                ChestStatus.PUBLISHED))
                .thenReturn(List.of(first, fifth));
        when(rewardRepository.findByOrganizationIdAndChestIdInAndDeletedFalseOrderByChestIdAscPositionAscIdAsc(ORG,List.of(1L, 5L)))
                .thenReturn(List.of(prize(1L, 0, ChestRarity.COMMON), prize(5L, 0, ChestRarity.RARE)));

        List<ChestStudentViewDto> views = service.list(ORG, COURSE, STUDENT);

        assertThat(views).extracting(ChestStudentViewDto::chestId).containsExactly(1L, 5L);
        assertThat(views).allSatisfy(view -> assertThat(view.prizes()).hasSize(1));
    }

    @Test
    void list_should_notQueryPrizes_when_noChestIsPublished() {
        when(chestRepository.findByOrganizationIdAndCourseIdAndStatusAndDeletedFalseOrderByIdAsc(ORG, COURSE,
                ChestStatus.PUBLISHED))
                .thenReturn(List.of());

        assertThat(service.list(ORG, COURSE, STUDENT)).isEmpty();
        verifyNoInteractions(rewardRepository, purchaseCounter, periodResolver);
    }

    @Test
    void list_should_skipABrokenChest_withAWarning_andKeepTheOthers() {
        ChestEntity broken = chest(2L, true);
        when(chestRepository.findByOrganizationIdAndCourseIdAndStatusAndDeletedFalseOrderByIdAsc(ORG, COURSE,
                ChestStatus.PUBLISHED))
                .thenReturn(List.of(chest(1L, true), broken, chest(3L, false)));
        when(rewardRepository.findByOrganizationIdAndChestIdInAndDeletedFalseOrderByChestIdAscPositionAscIdAsc(ORG,List.of(1L, 2L, 3L)))
                .thenReturn(List.of(prize(1L, 0, ChestRarity.COMMON), prize(3L, 0, ChestRarity.COMMON)));

        List<ChestStudentViewDto> views = service.list(ORG, COURSE, STUDENT);

        assertThat(views).extracting(ChestStudentViewDto::chestId).containsExactly(1L, 3L);
        assertThat(logs.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage()).contains("2").contains(COURSE);
        });
    }

    @Test
    void list_should_skipAChestWhoseOnlyRarityWithPrizesHasNoWeight_evenWithTheSwitchOff() {
        ChestEntity zeroWeight = chest(4L, false);
        zeroWeight.setWeightCommon(0);
        when(chestRepository.findByOrganizationIdAndCourseIdAndStatusAndDeletedFalseOrderByIdAsc(ORG, COURSE,
                ChestStatus.PUBLISHED))
                .thenReturn(List.of(zeroWeight));
        when(rewardRepository.findByOrganizationIdAndChestIdInAndDeletedFalseOrderByChestIdAscPositionAscIdAsc(ORG,List.of(4L)))
                .thenReturn(List.of(prize(4L, 0, ChestRarity.COMMON)));

        assertThat(service.list(ORG, COURSE, STUDENT)).isEmpty();
    }

    @Test
    void detail_should_showEachPrizeWithItsRarityAndProbability_when_theSwitchIsOn() {
        stubDetail(chest(5L, true), List.of(prize(5L, 0, ChestRarity.COMMON), prize(5L, 1, ChestRarity.COMMON),
                prize(5L, 2, ChestRarity.COMMON), prize(5L, 3, ChestRarity.RARE)));

        ChestStudentViewDto view = service.detail(ORG, COURSE, 5L, STUDENT);

        assertThat(view.showProbabilities()).isTrue();
        assertThat(view.prizes()).extracting(ChestStudentPrizeDto::probability).containsExactly(
                new BigDecimal("23.53"), new BigDecimal("23.53"), new BigDecimal("23.53"), new BigDecimal("29.41"));
        assertThat(view.prizes()).extracting(ChestStudentPrizeDto::rarity).containsExactly(
                ChestRarity.COMMON, ChestRarity.COMMON, ChestRarity.COMMON, ChestRarity.RARE);
    }

    @Test
    void detail_should_hideEveryProbability_when_theSwitchIsOff() {
        stubDetail(chest(5L, false), List.of(prize(5L, 0, ChestRarity.COMMON), prize(5L, 1, ChestRarity.RARE)));

        ChestStudentViewDto view = service.detail(ORG, COURSE, 5L, STUDENT);

        assertThat(view.showProbabilities()).isFalse();
        assertThat(view.prizes()).extracting(ChestStudentPrizeDto::probability).containsOnlyNulls();
        assertThat(view.prizes()).extracting(ChestStudentPrizeDto::rarity)
                .containsExactly(ChestRarity.COMMON, ChestRarity.RARE);
    }

    @Test
    void detail_should_leaveOutPrizesThatCannotBeDrawn_withTheSwitchOnOrOff() {
        ChestEntity shown = chest(5L, true);
        shown.setWeightLegendary(0);
        ChestEntity hidden = chest(6L, false);
        hidden.setWeightLegendary(0);
        stubDetail(shown, List.of(prize(5L, 0, ChestRarity.COMMON), prize(5L, 1, ChestRarity.LEGENDARY)));
        stubDetail(hidden, List.of(prize(6L, 0, ChestRarity.COMMON), prize(6L, 1, ChestRarity.LEGENDARY)));

        assertThat(service.detail(ORG, COURSE, 5L, STUDENT).prizes()).singleElement().satisfies(prize -> {
            assertThat(prize.rarity()).isEqualTo(ChestRarity.COMMON);
            assertThat(prize.probability()).isEqualTo(new BigDecimal("100.00"));
        });
        assertThat(service.detail(ORG, COURSE, 6L, STUDENT).prizes()).extracting(ChestStudentPrizeDto::rarity)
                .containsExactly(ChestRarity.COMMON);
    }

    @Test
    void detail_should_beNotFound_forADraftOrDeactivatedChest_withoutReadingItsPrizes() {
        ChestEntity draft = chest(2L, true);
        draft.setStatus(ChestStatus.DRAFT);
        ChestEntity deactivated = chest(3L, true);
        deactivated.setStatus(ChestStatus.DEACTIVATED);
        when(chestRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(ORG,2L, COURSE)).thenReturn(Optional.of(draft));
        when(chestRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(ORG,3L, COURSE)).thenReturn(Optional.of(deactivated));

        assertThatThrownBy(() -> service.detail(ORG, COURSE, 2L, STUDENT)).isInstanceOf(ChestNotFoundException.class);
        assertThatThrownBy(() -> service.detail(ORG, COURSE, 3L, STUDENT)).isInstanceOf(ChestNotFoundException.class);
        verifyNoInteractions(rewardRepository);
    }

    @Test
    void detail_should_beNotFound_throughAnotherCourse_withoutReadingItsPrizes() {
        when(chestRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(ORG,6L, COURSE)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.detail(ORG, COURSE, 6L, STUDENT)).isInstanceOf(ChestNotFoundException.class);
        verifyNoInteractions(rewardRepository);
    }

    @Test
    void detail_should_beNotFound_forABrokenChest() {
        stubDetail(chest(2L, false), List.of());

        assertThatThrownBy(() -> service.detail(ORG, COURSE, 2L, STUDENT)).isInstanceOf(ChestNotFoundException.class);
    }

    @Test
    void quota_should_beTheMaximum_minusThePurchasesSinceThePeriodStart() {
        ChestEntity chest = limited(chest(5L, true), 2, ChestLimitPeriod.WEEK);
        stubDetail(chest, List.of(prize(5L, 0, ChestRarity.COMMON)));
        when(periodResolver.periodStart(ChestLimitPeriod.WEEK)).thenReturn(WEEK_START);
        when(purchaseCounter.countPurchases(ORG, 5L, STUDENT, WEEK_START)).thenReturn(0L, 1L, 3L);

        assertThat(service.detail(ORG, COURSE, 5L, STUDENT).purchaseLimit().remainingInPeriod()).isEqualTo(2);
        assertThat(service.detail(ORG, COURSE, 5L, STUDENT).purchaseLimit().remainingInPeriod()).isEqualTo(1);
        assertThat(service.detail(ORG, COURSE, 5L, STUDENT).purchaseLimit().remainingInPeriod()).isZero();
    }

    @Test
    void quota_should_passNoLowerBound_forTheCohort() {
        ChestEntity chest = limited(chest(5L, true), 3, ChestLimitPeriod.COHORT);
        stubDetail(chest, List.of(prize(5L, 0, ChestRarity.COMMON)));
        when(periodResolver.periodStart(ChestLimitPeriod.COHORT)).thenReturn(null);
        when(purchaseCounter.countPurchases(ORG, 5L, STUDENT, null)).thenReturn(1L);

        assertThat(service.detail(ORG, COURSE, 5L, STUDENT).purchaseLimit().remainingInPeriod()).isEqualTo(2);
    }

    @Test
    void quota_should_stayAtZero_whenTheCounterReportsMoreThanAnInt() {
        ChestEntity chest = limited(chest(5L, true), 2, ChestLimitPeriod.DAY);
        stubDetail(chest, List.of(prize(5L, 0, ChestRarity.COMMON)));
        when(periodResolver.periodStart(ChestLimitPeriod.DAY)).thenReturn(WEEK_START);
        when(purchaseCounter.countPurchases(ORG, 5L, STUDENT, WEEK_START)).thenReturn(Long.MAX_VALUE);

        assertThat(service.detail(ORG, COURSE, 5L, STUDENT).purchaseLimit().remainingInPeriod()).isZero();
    }

    @Test
    void chestWithoutLimit_should_neverAskTheCounter() {
        when(chestRepository.findByOrganizationIdAndCourseIdAndStatusAndDeletedFalseOrderByIdAsc(ORG, COURSE,
                ChestStatus.PUBLISHED))
                .thenReturn(List.of(chest(5L, true)));
        when(rewardRepository.findByOrganizationIdAndChestIdInAndDeletedFalseOrderByChestIdAscPositionAscIdAsc(ORG,List.of(5L)))
                .thenReturn(List.of(prize(5L, 0, ChestRarity.COMMON)));

        assertThat(service.list(ORG, COURSE, STUDENT)).singleElement()
                .satisfies(view -> assertThat(view.purchaseLimit()).isNull());
        verifyNoInteractions(purchaseCounter, periodResolver);
    }

    @Test
    void detailWithoutLimit_should_neverAskTheCounter() {
        stubDetail(chest(5L, true), List.of(prize(5L, 0, ChestRarity.COMMON)));

        assertThat(service.detail(ORG, COURSE, 5L, STUDENT).purchaseLimit()).isNull();
        verifyNoInteractions(purchaseCounter, periodResolver);
    }

    @Test
    void list_should_countPurchasesOncePerPeriod_andSkipBrokenOrUnlimitedChests() {
        ChestEntity firstWeekly = limited(chest(1L, true), 2, ChestLimitPeriod.WEEK);
        ChestEntity secondWeekly = limited(chest(2L, true), 3, ChestLimitPeriod.WEEK);
        ChestEntity daily = limited(chest(3L, true), 1, ChestLimitPeriod.DAY);
        ChestEntity brokenWeekly = limited(chest(5L, true), 1, ChestLimitPeriod.WEEK);
        when(chestRepository.findByOrganizationIdAndCourseIdAndStatusAndDeletedFalseOrderByIdAsc(ORG, COURSE,
                ChestStatus.PUBLISHED))
                .thenReturn(List.of(firstWeekly, secondWeekly, daily, chest(4L, true), brokenWeekly));
        when(rewardRepository.findByOrganizationIdAndChestIdInAndDeletedFalseOrderByChestIdAscPositionAscIdAsc(ORG,
                List.of(1L, 2L, 3L, 4L, 5L))).thenReturn(List.of(prize(1L, 0, ChestRarity.COMMON),
                prize(2L, 0, ChestRarity.COMMON), prize(3L, 0, ChestRarity.COMMON), prize(4L, 0, ChestRarity.COMMON)));
        when(periodResolver.periodStart(ChestLimitPeriod.WEEK)).thenReturn(WEEK_START);
        when(periodResolver.periodStart(ChestLimitPeriod.DAY)).thenReturn(DAY_START);
        when(purchaseCounter.countPurchases(ORG, List.of(1L, 2L), STUDENT, WEEK_START)).thenReturn(Map.of(1L, 1L));
        when(purchaseCounter.countPurchases(ORG, List.of(3L), STUDENT, DAY_START)).thenReturn(Map.of(3L, 1L));

        List<ChestStudentViewDto> views = service.list(ORG, COURSE, STUDENT);

        assertThat(views).extracting(ChestStudentViewDto::chestId).containsExactly(1L, 2L, 3L, 4L);
        assertThat(views).extracting(view -> view.purchaseLimit() == null ? null
                : view.purchaseLimit().remainingInPeriod()).containsExactly(1, 3, 0, null);
        verify(purchaseCounter).countPurchases(ORG, List.of(1L, 2L), STUDENT, WEEK_START);
        verify(purchaseCounter).countPurchases(ORG, List.of(3L), STUDENT, DAY_START);
        verifyNoMoreInteractions(purchaseCounter);
    }

    @Test
    void list_should_neverReadPrizesOfOtherChests() {
        when(chestRepository.findByOrganizationIdAndCourseIdAndStatusAndDeletedFalseOrderByIdAsc(ORG, COURSE,
                ChestStatus.PUBLISHED))
                .thenReturn(List.of(chest(1L, true)));
        when(rewardRepository.findByOrganizationIdAndChestIdInAndDeletedFalseOrderByChestIdAscPositionAscIdAsc(
                eq(ORG), anyCollection()))
                .thenReturn(List.of(prize(1L, 0, ChestRarity.COMMON)));

        service.list(ORG, COURSE, STUDENT);

        verify(rewardRepository).findByOrganizationIdAndChestIdInAndDeletedFalseOrderByChestIdAscPositionAscIdAsc(ORG,
                List.of(1L));
    }

    private void stubDetail(ChestEntity chest, List<ChestRewardEntity> prizes) {
        when(chestRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(ORG,chest.getId(), COURSE)).thenReturn(Optional.of(chest));
        when(rewardRepository.findByOrganizationIdAndChestIdAndDeletedFalseOrderByPositionAscIdAsc(ORG, chest.getId()))
                .thenReturn(new ArrayList<>(prizes));
    }

    private static ChestEntity limited(ChestEntity chest, int max, ChestLimitPeriod period) {
        chest.setMaxPerStudent(max);
        chest.setLimitPeriod(period);
        return chest;
    }

    private static ChestEntity chest(Long id, boolean showProbabilities) {
        ChestEntity chest = ChestEntity.builder().id(id).courseId(COURSE).createdBy("prof-1").name("Cofre " + id)
                .coinPrice(100).status(ChestStatus.PUBLISHED).showProbabilities(showProbabilities).build();
        chest.setOrganizationId(ORG);
        return chest;
    }

    private static ChestRewardEntity prize(Long chestId, int position, ChestRarity rarity) {
        return ChestRewardEntity.builder().id(chestId * 100 + position).chestId(chestId).position(position)
                .rarity(rarity).rewardKind(ChestRewardKind.ITEM).sourceOfferId(900L).itemValue(50)
                .itemSnapshot(AuctionItemSnapshot.builder().itemType(ItemType.SHIELD).itemName("Escudo")
                        .charges(1).applicableChallenges(ChallengeApplicability.ALL).build())
                .build();
    }
}
