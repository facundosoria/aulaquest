package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.ResourceChangedPublisher;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestPrizeRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestPrizeResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestPurchaseLimitDto;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestRarityWeightsDto;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestWarningDto;
import ar.edu.utn.frc.tup.p4.dtos.common.FieldErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.events.ResourceChangedPayloadDto;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.ChestEntity;
import ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity;
import ar.edu.utn.frc.tup.p4.exceptions.ChestInvalidParametersException;
import ar.edu.utn.frc.tup.p4.exceptions.ChestNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.ChestStateConflictException;
import ar.edu.utn.frc.tup.p4.exceptions.ChestVersionConflictException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.mappers.ChestMapper;
import ar.edu.utn.frc.tup.p4.models.chests.ChestPrizeResolution;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ChestLimitPeriod;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRarity;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRewardKind;
import ar.edu.utn.frc.tup.p4.models.enums.ChestStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ChestWarningCode;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ChestRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChestRewardRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.OptimisticLockingFailureException;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("ChestManageServiceImpl: create, edit, publish, deactivate and discard chests (US-12002 T05)")
class ChestManageServiceImplTest {

    private static final String COURSE = "cohort-a";
    private static final String PROFESSOR = ar.edu.utn.frc.tup.p4.support.TestUsers.id("chest-professor");
    private static final Long CHEST_ID = 5L;
    private static final long SHIELD_A = 7L;
    private static final long SHIELD_B = 9L;
    private static final long LIFE = 8L;

    @Mock
    private ChestRepository chestRepository;

    @Mock
    private ChestRewardRepository rewardRepository;

    @Mock
    private ChestPrizeResolver prizeResolver;

    @Mock
    private ResourceChangedPublisher resourceChangedPublisher;

    private ChestManageServiceImpl service;

    /** Value and copy of each offer as the resolver would copy it now. */
    private final Map<Long, Integer> offerValues = new HashMap<>();

    /** Offers the resolver reports as sold out. */
    private final List<Long> soldOut = new ArrayList<>();

    private long nextPrizeId = 100L;

    @BeforeEach
    void setUp() {
        ChestRules rules = new ChestRules();
        service = new ChestManageServiceImpl(chestRepository, rewardRepository, rules, new ChestEvaluator(),
                prizeResolver, new ChestPrizeMerger(), new ChestMapper(rules), resourceChangedPublisher);
        offerValues.put(SHIELD_A, 40);
        offerValues.put(SHIELD_B, 120);
        offerValues.put(LIFE, 100);
        when(prizeResolver.resolve(eq(ORG_A), eq(COURSE), anyList())).thenAnswer(inv -> fakeResolve(inv.getArgument(2)));
        when(chestRepository.saveAndFlush(any(ChestEntity.class))).thenAnswer(inv -> {
            ChestEntity chest = inv.getArgument(0);
            if (chest.getId() == null) {
                chest.setId(CHEST_ID);
            }
            return chest;
        });
        when(rewardRepository.saveAll(anyList())).thenAnswer(inv -> {
            List<ChestRewardEntity> prizes = inv.getArgument(0);
            prizes.stream().filter(p -> p.getId() == null).forEach(p -> p.setId(nextPrizeId++));
            return prizes;
        });
    }

    @Nested
    @DisplayName("lookup")
    class Lookup {

        @Test
        void chestOfAnotherCourseOrDeleted_should_beNotFound_withoutReadingPrizes() {
            when(chestRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(ORG_A, CHEST_ID, COURSE)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.update(ORG_A, COURSE, CHEST_ID,
                    request(List.of(prize(SHIELD_A, null)), 0L)))
                    .isInstanceOfSatisfying(ChestNotFoundException.class,
                            ex -> assertThat(ex.getParams()).containsEntry("chestId", CHEST_ID));
            assertThatThrownBy(() -> service.publish(ORG_A, COURSE, CHEST_ID))
                    .isInstanceOf(ChestNotFoundException.class);
            assertThatThrownBy(() -> service.deactivate(ORG_A, COURSE, CHEST_ID))
                    .isInstanceOf(ChestNotFoundException.class);
            assertThatThrownBy(() -> service.discard(ORG_A, COURSE, CHEST_ID))
                    .isInstanceOf(ChestNotFoundException.class);

            verifyNoInteractions(rewardRepository);
        }
    }

    @Nested
    @DisplayName("create")
    class Create {

        @Test
        void twoShieldsAndALife_should_beSavedAsDraft_withSuggestedRarities_andDefaults() {
            ChestRequestDto request = ChestRequestDto.builder().name("Cofre de bronce").coinPrice(100)
                    .prizes(List.of(prize(SHIELD_A, null), prize(SHIELD_B, null), prize(LIFE, null))).build();

            ChestResponseDto response = service.create(ORG_A, COURSE, PROFESSOR, request);

            ArgumentCaptor<ChestEntity> chest = ArgumentCaptor.forClass(ChestEntity.class);
            verify(chestRepository).saveAndFlush(chest.capture());
            assertThat(chest.getValue().getStatus()).isEqualTo(ChestStatus.DRAFT);
            assertThat(chest.getValue().getCourseId()).isEqualTo(COURSE);
            assertThat(chest.getValue().getCreatedBy()).isEqualTo(PROFESSOR);
            assertThat(chest.getValue().getShowProbabilities()).isTrue();
            assertThat(response.iconShape()).isEqualTo(1);
            assertThat(response.iconVariant()).isEqualTo("default");
            assertThat(response.rarityWeights()).isEqualTo(ChestRarityWeightsDto.defaults());
            List<ChestRewardEntity> prizes = savedPrizes();
            assertThat(prizes).extracting(ChestRewardEntity::getRarity)
                    .containsExactly(ChestRarity.COMMON, ChestRarity.RARE, ChestRarity.RARE);
            assertThat(prizes).extracting(ChestRewardEntity::getPosition).containsExactly(0, 1, 2);
            assertThat(prizes).extracting(ChestRewardEntity::getChestId).containsOnly(CHEST_ID);
            assertThat(response.prizes()).extracting(ChestPrizeResponseDto::suggestedRarity)
                    .containsExactly(ChestRarity.COMMON, ChestRarity.RARE, ChestRarity.RARE);
            assertThat(response.prizes()).extracting(ChestPrizeResponseDto::probability).doesNotContainNull();
            assertThat(response.status()).isEqualTo(ChestStatus.DRAFT);
        }

        @Test
        void chosenRarity_and_purchaseLimit_should_beKept_andVersionIgnored() {
            ChestRequestDto request = ChestRequestDto.builder().name("Cofre").description("Parcial").coinPrice(100)
                    .showProbabilities(Boolean.FALSE).rarityWeights(new ChestRarityWeightsDto(10, 20, 30, 40))
                    .purchaseLimit(new ChestPurchaseLimitDto(2, ChestLimitPeriod.WEEK))
                    .prizes(List.of(prize(SHIELD_A, ChestRarity.LEGENDARY))).version(9L).build();

            ChestResponseDto response = service.create(ORG_A, COURSE, PROFESSOR, request);

            assertThat(savedPrizes().get(0).getRarity()).isEqualTo(ChestRarity.LEGENDARY);
            assertThat(response.description()).isEqualTo("Parcial");
            assertThat(response.showProbabilities()).isFalse();
            assertThat(response.rarityWeights()).isEqualTo(new ChestRarityWeightsDto(10, 20, 30, 40));
            assertThat(response.purchaseLimit()).isEqualTo(new ChestPurchaseLimitDto(2, ChestLimitPeriod.WEEK));
        }

        @Test
        void prizeWorthMore_should_saveAndWarn() {
            offerValues.put(SHIELD_B, 150);

            ChestResponseDto response = service.create(ORG_A, COURSE, PROFESSOR, request(List.of(prize(SHIELD_B, null)), null));

            verify(chestRepository).saveAndFlush(any());
            assertThat(response.warnings()).extracting(ChestWarningDto::code)
                    .contains(ChestWarningCode.PRIZE_WORTH_MORE_THAN_CHEST);
        }

        @Test
        void soldOutWarning_should_comeBeforeEvaluationWarnings() {
            offerValues.put(SHIELD_B, 150);
            soldOut.add(SHIELD_B);

            ChestResponseDto response = service.create(ORG_A, COURSE, PROFESSOR, request(List.of(prize(SHIELD_B, null)), null));

            assertThat(response.warnings().get(0).code()).isEqualTo(ChestWarningCode.OFFER_SOLD_OUT);
            assertThat(response.warnings()).extracting(ChestWarningDto::code)
                    .contains(ChestWarningCode.PRIZE_WORTH_MORE_THAN_CHEST);
        }

        @Test
        void invalidRequest_should_saveNothing() {
            assertThatThrownBy(() -> service.create(ORG_A, COURSE, PROFESSOR, request(List.of(), null)))
                    .isInstanceOf(ChestInvalidParametersException.class);

            verify(chestRepository, never()).saveAndFlush(any());
            verifyNoInteractions(prizeResolver);
        }

        @Test
        void invalidOffer_should_saveNothing() {
            when(prizeResolver.resolve(eq(ORG_A), eq(COURSE), anyList())).thenThrow(new ChestInvalidParametersException(
                    List.of(FieldErrorApi.of("prizes[0].source_offer_id", "x", MarketErrorCode.VALIDATION_INVALID_VALUE))));

            assertThatThrownBy(() -> service.create(ORG_A, COURSE, PROFESSOR, request(List.of(prize(SHIELD_A, null)), null)))
                    .isInstanceOf(ChestInvalidParametersException.class);

            verify(chestRepository, never()).saveAndFlush(any());
            verify(rewardRepository, never()).saveAll(anyList());
        }

        @Test
        void nothingToDraw_should_saveNothing() {
            ChestRequestDto request = ChestRequestDto.builder().name("Cofre").coinPrice(100)
                    .rarityWeights(new ChestRarityWeightsDto(60, 0, 0, 0))
                    .prizes(List.of(prize(SHIELD_B, null))).build();

            assertThatThrownBy(() -> service.create(ORG_A, COURSE, PROFESSOR, request))
                    .isInstanceOf(ChestInvalidParametersException.class);

            verify(chestRepository, never()).saveAndFlush(any());
        }
    }

    @Nested
    @DisplayName("update")
    class Update {

        @Test
        void missingVersion_should_failBeforeReadingTheChest() {
            assertThatThrownBy(() -> service.update(ORG_A, COURSE, CHEST_ID,
                    request(List.of(prize(SHIELD_A, null)), null)))
                    .isInstanceOfSatisfying(ChestInvalidParametersException.class, ex -> assertThat(ex.getErrors())
                            .extracting(FieldErrorApi::getField).containsExactly("version"));

            verify(chestRepository, never()).findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(eq(ORG_A), anyLong(), anyString());
        }

        @Test
        void staleVersion_should_conflict_andWriteNothing() {
            stubChest(ChestStatus.DRAFT, 3L, storedPrize(11L, SHIELD_A, 0, ChestRarity.COMMON, 40));

            assertThatThrownBy(() -> service.update(ORG_A, COURSE, CHEST_ID,
                    request(List.of(prize(SHIELD_A, null)), 2L)))
                    .isInstanceOfSatisfying(ChestVersionConflictException.class,
                            ex -> assertThat(ex.getParams()).containsEntry("currentVersion", 3L));

            verify(chestRepository, never()).saveAndFlush(any());
            verify(rewardRepository, never()).saveAll(anyList());
        }

        @Test
        void concurrentWrite_should_beAVersionConflict() {
            stubChest(ChestStatus.DRAFT, 1L, storedPrize(11L, SHIELD_A, 0, ChestRarity.COMMON, 40));
            when(chestRepository.saveAndFlush(any())).thenThrow(new OptimisticLockingFailureException("race"));

            assertThatThrownBy(() -> service.update(ORG_A, COURSE, CHEST_ID,
                    request(List.of(prize(SHIELD_A, null)), 1L)))
                    .isInstanceOf(ChestVersionConflictException.class)
                    .hasCauseInstanceOf(OptimisticLockingFailureException.class);

            verify(rewardRepository, never()).saveAll(anyList());
        }

        @Test
        void editedSourceOffer_should_notChangeTheKeptCopy() {
            ChestRewardEntity kept = storedPrize(11L, SHIELD_A, 0, ChestRarity.COMMON, 40);
            stubChest(ChestStatus.PUBLISHED, 1L, kept);
            offerValues.put(SHIELD_A, 60);

            ChestRequestDto request = ChestRequestDto.builder().name("Nuevo nombre").coinPrice(100)
                    .prizes(List.of(prize(SHIELD_A, null))).version(1L).build();
            ChestResponseDto response = service.update(ORG_A, COURSE, CHEST_ID, request);

            verifyNoInteractions(prizeResolver);
            assertThat(response.name()).isEqualTo("Nuevo nombre");
            assertThat(response.prizes().get(0).itemValue()).isEqualTo(40);
            assertThat(response.prizes().get(0).charges()).isEqualTo(3);
            assertThat(kept.getItemSnapshot().getCharges()).isEqualTo(3);
        }

        @Test
        void icon_should_changeOnAPublishedChest_and_beKeptWhenOmitted() {
            ChestRewardEntity kept = storedPrize(11L, SHIELD_A, 0, ChestRarity.COMMON, 40);
            stubChest(ChestStatus.PUBLISHED, 1L, kept);

            ChestRequestDto picked = ChestRequestDto.builder().name("Cofre").coinPrice(100).iconShape(4)
                    .iconVariant("emerald").prizes(List.of(prize(SHIELD_A, null))).version(1L).build();
            ChestResponseDto changed = service.update(ORG_A, COURSE, CHEST_ID, picked);

            assertThat(changed.iconShape()).isEqualTo(4);
            assertThat(changed.iconVariant()).isEqualTo("emerald");

            ChestResponseDto omitted = service.update(ORG_A, COURSE, CHEST_ID,
                    request(List.of(prize(SHIELD_A, null)), 1L));

            assertThat(omitted.iconShape()).isEqualTo(4);
            assertThat(omitted.iconVariant()).isEqualTo("emerald");
        }

        @Test
        void keptPrizeOfADeletedOffer_should_stillBeEditable() {
            ChestRewardEntity kept = storedPrize(11L, 77L, 0, ChestRarity.COMMON, 40);
            stubChest(ChestStatus.DRAFT, 0L, kept);

            ChestResponseDto response = service.update(ORG_A, COURSE, CHEST_ID,
                    request(List.of(prize(77L, null)), 0L));

            verifyNoInteractions(prizeResolver);
            assertThat(response.prizes()).extracting(ChestPrizeResponseDto::prizeId).containsExactly(11L);
        }

        @Test
        void reorder_should_keepIdsAndCopies() {
            ChestRewardEntity shield = storedPrize(11L, SHIELD_A, 0, ChestRarity.COMMON, 40);
            ChestRewardEntity life = storedPrize(12L, LIFE, 1, ChestRarity.RARE, 100);
            stubChest(ChestStatus.DRAFT, 0L, shield, life);

            ChestResponseDto response = service.update(ORG_A, COURSE, CHEST_ID,
                    request(List.of(prize(LIFE, null), prize(SHIELD_A, null)), 0L));

            assertThat(response.prizes()).extracting(ChestPrizeResponseDto::prizeId).containsExactly(12L, 11L);
            assertThat(response.prizes()).extracting(ChestPrizeResponseDto::position).containsExactly(0, 1);
            verifyNoInteractions(prizeResolver);
        }

        @Test
        void removedAndAdded_should_markTheRemovedDeleted_andResolveOnlyTheNewOffer() {
            ChestRewardEntity shieldA = storedPrize(11L, SHIELD_A, 0, ChestRarity.COMMON, 40);
            ChestRewardEntity shieldB = storedPrize(12L, SHIELD_B, 1, ChestRarity.RARE, 120);
            stubChest(ChestStatus.DRAFT, 0L, shieldA, shieldB);

            ChestResponseDto response = service.update(ORG_A, COURSE, CHEST_ID,
                    request(List.of(prize(SHIELD_A, null), prize(LIFE, null)), 0L));

            ArgumentCaptor<List<ChestPrizeRequestDto>> resolved = listCaptor();
            verify(prizeResolver).resolve(eq(ORG_A), eq(COURSE), resolved.capture());
            assertThat(resolved.getValue()).extracting(ChestPrizeRequestDto::sourceOfferId).containsExactly(LIFE);
            assertThat(shieldB.getDeleted()).isTrue();
            assertThat(savedPrizes()).contains(shieldB);
            assertThat(response.prizes()).extracting(ChestPrizeResponseDto::sourceOfferId)
                    .containsExactly(SHIELD_A, LIFE);
            assertThat(response.prizes()).extracting(ChestPrizeResponseDto::position).containsExactly(0, 1);
            assertThat(savedPrizes()).filteredOn(p -> LIFE == p.getSourceOfferId())
                    .extracting(ChestRewardEntity::getChestId).containsOnly(CHEST_ID);
        }

        @Test
        void repeatedOffer_should_keepTheStoredAndCopyOneMore() {
            stubChest(ChestStatus.DRAFT, 0L, storedPrize(11L, SHIELD_A, 0, ChestRarity.COMMON, 40),
                    storedPrize(12L, SHIELD_A, 1, ChestRarity.COMMON, 40));

            ChestResponseDto response = service.update(ORG_A, COURSE, CHEST_ID,
                    request(List.of(prize(SHIELD_A, null), prize(SHIELD_A, null), prize(SHIELD_A, null)), 0L));

            ArgumentCaptor<List<ChestPrizeRequestDto>> resolved = listCaptor();
            verify(prizeResolver).resolve(eq(ORG_A), eq(COURSE), resolved.capture());
            assertThat(resolved.getValue()).hasSize(1);
            assertThat(response.prizes()).hasSize(3);
            assertThat(response.prizes().subList(0, 2)).extracting(ChestPrizeResponseDto::prizeId)
                    .containsExactly(11L, 12L);
        }

        @Test
        void newPrizeErrors_and_warnings_should_carryTheRequestIndex() {
            stubChest(ChestStatus.DRAFT, 0L, storedPrize(11L, SHIELD_A, 0, ChestRarity.COMMON, 40));
            soldOut.add(LIFE);

            ChestResponseDto response = service.update(ORG_A, COURSE, CHEST_ID,
                    request(List.of(prize(SHIELD_A, null), prize(LIFE, null)), 0L));

            assertThat(response.warnings()).filteredOn(w -> w.code() == ChestWarningCode.OFFER_SOLD_OUT)
                    .extracting(ChestWarningDto::prizePosition).containsExactly(1);

            when(prizeResolver.resolve(eq(ORG_A), eq(COURSE), anyList())).thenThrow(new ChestInvalidParametersException(
                    List.of(FieldErrorApi.of("prizes[0].source_offer_id", "La oferta no existe en este curso.",
                            MarketErrorCode.VALIDATION_INVALID_VALUE))));
            stubChest(ChestStatus.DRAFT, 0L, storedPrize(11L, SHIELD_A, 0, ChestRarity.COMMON, 40));

            assertThatThrownBy(() -> service.update(ORG_A, COURSE, CHEST_ID,
                    request(List.of(prize(SHIELD_A, null), prize(99L, null)), 0L)))
                    .isInstanceOfSatisfying(ChestInvalidParametersException.class, ex -> {
                        assertThat(ex.getErrors()).extracting(FieldErrorApi::getField)
                                .containsExactly("prizes[1].source_offer_id");
                        assertThat(ex.getErrors()).extracting(FieldErrorApi::getCode)
                                .containsExactly(MarketErrorCode.VALIDATION_INVALID_VALUE);
                    });
        }

        @Test
        void draftPrizeWithoutRarity_should_beSuggestedWithTheNewPrice() {
            stubChest(ChestStatus.DRAFT, 0L, storedPrize(11L, SHIELD_B, 0, ChestRarity.RARE, 120));

            ChestRequestDto request = ChestRequestDto.builder().name("Cofre").coinPrice(200)
                    .prizes(List.of(prize(SHIELD_B, null))).version(0L).build();
            ChestResponseDto response = service.update(ORG_A, COURSE, CHEST_ID, request);

            assertThat(response.prizes().get(0).rarity()).isEqualTo(ChestRarity.COMMON);
        }

        @Test
        void publishedPrizeWithoutRarity_should_keepTheStoredOne_whenThePriceChanges() {
            stubChest(ChestStatus.PUBLISHED, 0L, storedPrize(11L, SHIELD_B, 0, ChestRarity.RARE, 120));

            ChestRequestDto request = ChestRequestDto.builder().name("Cofre").coinPrice(200)
                    .prizes(List.of(prize(SHIELD_B, null))).version(0L).build();
            ChestResponseDto response = service.update(ORG_A, COURSE, CHEST_ID, request);

            assertThat(response.prizes().get(0).rarity()).isEqualTo(ChestRarity.RARE);
            assertThat(response.prizes().get(0).suggestedRarity()).isEqualTo(ChestRarity.COMMON);
            assertThat(response.coinPrice()).isEqualTo(200);
            assertThat(response.status()).isEqualTo(ChestStatus.PUBLISHED);
        }

        @Test
        void publishedChestWithNewPrizes_should_conflictOnPrizes_andWriteNothing() {
            stubChest(ChestStatus.DEACTIVATED, 0L, storedPrize(11L, SHIELD_A, 0, ChestRarity.COMMON, 40));

            assertThatThrownBy(() -> service.update(ORG_A, COURSE, CHEST_ID,
                    request(List.of(prize(SHIELD_A, null), prize(LIFE, null)), 0L)))
                    .isInstanceOfSatisfying(ChestStateConflictException.class,
                            ex -> assertThat(ex.getField()).isEqualTo("prizes"));

            verify(chestRepository, never()).saveAndFlush(any());
            verifyNoInteractions(prizeResolver);
        }

        @Test
        void everyEdit_should_markTheChestEdited() {
            ChestEntity chest = stubChest(ChestStatus.DRAFT, 0L,
                    storedPrize(11L, SHIELD_A, 0, ChestRarity.COMMON, 40));

            service.update(ORG_A, COURSE, CHEST_ID, request(List.of(prize(SHIELD_A, ChestRarity.RARE)), 0L));

            assertThat(chest.getUpdatedAt()).isNotNull();
        }

        @Test
        void invalidBody_should_failBeforeTheVersionMatch() {
            stubChest(ChestStatus.DRAFT, 3L, storedPrize(11L, SHIELD_A, 0, ChestRarity.COMMON, 40));

            assertThatThrownBy(() -> service.update(ORG_A, COURSE, CHEST_ID, request(List.of(), 2L)))
                    .isInstanceOf(ChestInvalidParametersException.class);
        }
    }

    @Nested
    @DisplayName("status changes")
    class StatusChanges {

        @Test
        void publishDraft_should_returnProbabilitiesAndWarnings() {
            stubChest(ChestStatus.DRAFT, 0L, storedPrize(11L, SHIELD_B, 0, ChestRarity.RARE, 150));

            ChestResponseDto response = service.publish(ORG_A, COURSE, CHEST_ID);

            assertThat(response.status()).isEqualTo(ChestStatus.PUBLISHED);
            assertThat(response.prizes().get(0).probability()).isEqualByComparingTo("100.00");
            assertThat(response.warnings()).extracting(ChestWarningDto::code)
                    .contains(ChestWarningCode.PRIZE_WORTH_MORE_THAN_CHEST);
            verifyNoInteractions(prizeResolver);
        }

        @Test
        void publishDeactivated_should_reactivate() {
            ChestEntity chest = stubChest(ChestStatus.DEACTIVATED, 2L,
                    storedPrize(11L, SHIELD_A, 0, ChestRarity.COMMON, 40));

            service.publish(ORG_A, COURSE, CHEST_ID);

            assertThat(chest.getStatus()).isEqualTo(ChestStatus.PUBLISHED);
            verify(chestRepository).saveAndFlush(chest);
        }

        @Test
        void publishTwice_should_conflict() {
            stubChest(ChestStatus.PUBLISHED, 0L, storedPrize(11L, SHIELD_A, 0, ChestRarity.COMMON, 40));

            assertThatThrownBy(() -> service.publish(ORG_A, COURSE, CHEST_ID))
                    .isInstanceOf(ChestStateConflictException.class);
            verify(chestRepository, never()).saveAndFlush(any());
        }

        @Test
        void publishWithoutPrizes_should_beInvalid_andKeepTheStatus() {
            ChestEntity chest = stubChest(ChestStatus.DRAFT, 0L);

            assertThatThrownBy(() -> service.publish(ORG_A, COURSE, CHEST_ID))
                    .isInstanceOfSatisfying(ChestInvalidParametersException.class, ex -> assertThat(ex.getErrors())
                            .extracting(FieldErrorApi::getField).containsExactly("prizes"));
            assertThat(chest.getStatus()).isEqualTo(ChestStatus.DRAFT);
        }

        @Test
        void publishWithNothingToDraw_should_beInvalid_andKeepTheStatus() {
            ChestEntity chest = stubChest(ChestStatus.DRAFT, 0L, storedPrize(11L, SHIELD_A, 0, ChestRarity.RARE, 40));
            chest.setWeightRare(0);

            assertThatThrownBy(() -> service.publish(ORG_A, COURSE, CHEST_ID))
                    .isInstanceOf(ChestInvalidParametersException.class);
            assertThat(chest.getStatus()).isEqualTo(ChestStatus.DRAFT);
            verify(chestRepository, never()).saveAndFlush(any());
        }

        @Test
        void deactivatePublished_should_keepThePrizes() {
            ChestRewardEntity prize = storedPrize(11L, SHIELD_A, 0, ChestRarity.COMMON, 40);
            ChestEntity chest = stubChest(ChestStatus.PUBLISHED, 0L, prize);

            ChestResponseDto response = service.deactivate(ORG_A, COURSE, CHEST_ID);

            assertThat(chest.getStatus()).isEqualTo(ChestStatus.DEACTIVATED);
            assertThat(response.prizes()).extracting(ChestPrizeResponseDto::prizeId).containsExactly(11L);
            assertThat(prize.getDeleted()).isFalse();
            verify(rewardRepository, never()).saveAll(anyList());
        }

        @Test
        void deactivateDraft_should_conflict() {
            stubChest(ChestStatus.DRAFT, 0L, storedPrize(11L, SHIELD_A, 0, ChestRarity.COMMON, 40));

            assertThatThrownBy(() -> service.deactivate(ORG_A, COURSE, CHEST_ID))
                    .isInstanceOf(ChestStateConflictException.class);
        }

        @Test
        void discardDraft_should_markChestAndPrizesDeleted() {
            ChestRewardEntity first = storedPrize(11L, SHIELD_A, 0, ChestRarity.COMMON, 40);
            ChestRewardEntity second = storedPrize(12L, LIFE, 1, ChestRarity.RARE, 100);
            ChestEntity chest = stubChest(ChestStatus.DRAFT, 0L, first, second);

            service.discard(ORG_A, COURSE, CHEST_ID);

            assertThat(chest.getDeleted()).isTrue();
            assertThat(first.getDeleted()).isTrue();
            assertThat(second.getDeleted()).isTrue();
            verify(chestRepository).saveAndFlush(chest);
            assertThat(savedPrizes()).containsExactly(first, second);
        }

        @Test
        void discardPublished_should_conflict() {
            ChestEntity chest = stubChest(ChestStatus.PUBLISHED, 0L,
                    storedPrize(11L, SHIELD_A, 0, ChestRarity.COMMON, 40));

            assertThatThrownBy(() -> service.discard(ORG_A, COURSE, CHEST_ID))
                    .isInstanceOf(ChestStateConflictException.class);
            assertThat(chest.getDeleted()).isFalse();
        }

        @Test
        void concurrentStatusChange_should_beAVersionConflict() {
            stubChest(ChestStatus.PUBLISHED, 0L, storedPrize(11L, SHIELD_A, 0, ChestRarity.COMMON, 40));
            when(chestRepository.saveAndFlush(any())).thenThrow(new OptimisticLockingFailureException("race"));

            assertThatThrownBy(() -> service.deactivate(ORG_A, COURSE, CHEST_ID))
                    .isInstanceOf(ChestVersionConflictException.class);
        }
    }

    @Nested
    @DisplayName("RESOURCE_CHANGED signal (tpi-market#445)")
    class ResourceChanged {

        private final ResourceChangedPayloadDto chestsSignal = new ResourceChangedPayloadDto("market.chests",
                Map.of("course_id", COURSE, "chest_id", String.valueOf(CHEST_ID)), "course_staff");

        @Test
        void create_should_signalTheChestOnce_afterSaving() {
            service.create(ORG_A, COURSE, PROFESSOR, request(List.of(prize(SHIELD_A, null)), null));

            InOrder order = inOrder(rewardRepository, resourceChangedPublisher);
            order.verify(rewardRepository).saveAll(anyList());
            order.verify(resourceChangedPublisher).publish(ORG_A, COURSE, CHEST_ID, chestsSignal);
            verifyNoMoreInteractions(resourceChangedPublisher);
        }

        @Test
        void update_should_signalTheChestOnce() {
            stubChest(ChestStatus.DRAFT, 0L, storedPrize(11L, SHIELD_A, 0, ChestRarity.COMMON, 40));

            service.update(ORG_A, COURSE, CHEST_ID, request(List.of(prize(SHIELD_A, null)), 0L));

            verify(resourceChangedPublisher).publish(ORG_A, COURSE, CHEST_ID, chestsSignal);
            verifyNoMoreInteractions(resourceChangedPublisher);
        }

        @Test
        void publishDeactivateAndDiscard_should_eachSignalTheChestOnce() {
            ChestEntity chest = stubChest(ChestStatus.DRAFT, 0L, storedPrize(11L, SHIELD_A, 0, ChestRarity.COMMON, 40));

            service.publish(ORG_A, COURSE, CHEST_ID);
            verify(resourceChangedPublisher, times(1)).publish(ORG_A, COURSE, CHEST_ID, chestsSignal);
            service.deactivate(ORG_A, COURSE, CHEST_ID);
            verify(resourceChangedPublisher, times(2)).publish(ORG_A, COURSE, CHEST_ID, chestsSignal);
            chest.setStatus(ChestStatus.DRAFT);
            service.discard(ORG_A, COURSE, CHEST_ID);
            verify(resourceChangedPublisher, times(3)).publish(ORG_A, COURSE, CHEST_ID, chestsSignal);
        }

        @Test
        void rejectedRequests_should_signalNothing() {
            assertThatThrownBy(() -> service.create(ORG_A, COURSE, PROFESSOR, request(List.of(), null)))
                    .isInstanceOf(ChestInvalidParametersException.class);
            stubChest(ChestStatus.PUBLISHED, 0L, storedPrize(11L, SHIELD_A, 0, ChestRarity.COMMON, 40));
            assertThatThrownBy(() -> service.update(ORG_A, COURSE, CHEST_ID,
                    request(List.of(prize(SHIELD_A, null)), 3L))).isInstanceOf(ChestVersionConflictException.class);
            assertThatThrownBy(() -> service.publish(ORG_A, COURSE, CHEST_ID))
                    .isInstanceOf(ChestStateConflictException.class);
            assertThatThrownBy(() -> service.discard(ORG_A, COURSE, CHEST_ID))
                    .isInstanceOf(ChestStateConflictException.class);
            when(chestRepository.saveAndFlush(any())).thenThrow(new OptimisticLockingFailureException("race"));
            assertThatThrownBy(() -> service.deactivate(ORG_A, COURSE, CHEST_ID))
                    .isInstanceOf(ChestVersionConflictException.class);

            verifyNoInteractions(resourceChangedPublisher);
        }
    }

    private ChestEntity stubChest(ChestStatus status, Long version, ChestRewardEntity... prizes) {
        ChestEntity chest = ChestEntity.builder().organizationId(ORG_A).id(CHEST_ID).courseId(COURSE).createdBy(PROFESSOR).name("Cofre")
                .coinPrice(100).status(status).version(version).build();
        when(chestRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(ORG_A, CHEST_ID, COURSE)).thenReturn(Optional.of(chest));
        when(rewardRepository.findByOrganizationIdAndChestIdAndDeletedFalseOrderByPositionAscIdAsc(ORG_A, CHEST_ID))
                .thenReturn(new ArrayList<>(List.of(prizes)));
        return chest;
    }

    private List<ChestRewardEntity> savedPrizes() {
        ArgumentCaptor<List<ChestRewardEntity>> captor = listCaptor();
        verify(rewardRepository).saveAll(captor.capture());
        return captor.getValue();
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static <T> ArgumentCaptor<List<T>> listCaptor() {
        return (ArgumentCaptor) ArgumentCaptor.forClass(List.class);
    }

    private ChestPrizeResolution fakeResolve(List<ChestPrizeRequestDto> prizes) {
        List<ChestRewardEntity> resolved = new ArrayList<>();
        List<ChestWarningDto> warnings = new ArrayList<>();
        for (int index = 0; index < prizes.size(); index++) {
            ChestPrizeRequestDto prize = prizes.get(index);
            resolved.add(ChestRewardEntity.builder().organizationId(ORG_A).rewardKind(ChestRewardKind.ITEM).position(index)
                    .rarity(prize.rarity()).sourceOfferId(prize.sourceOfferId())
                    .itemValue(offerValues.get(prize.sourceOfferId()))
                    .itemSnapshot(copyOf(prize.sourceOfferId(), 5)).build());
            if (soldOut.contains(prize.sourceOfferId())) {
                warnings.add(new ChestWarningDto(ChestWarningCode.OFFER_SOLD_OUT, "agotada", index, null));
            }
        }
        return new ChestPrizeResolution(resolved, warnings);
    }

    private static ChestRewardEntity storedPrize(Long id, Long offerId, int position, ChestRarity rarity, int value) {
        return ChestRewardEntity.builder().organizationId(ORG_A).id(id).chestId(CHEST_ID).rewardKind(ChestRewardKind.ITEM)
                .position(position).rarity(rarity).sourceOfferId(offerId).itemValue(value)
                .itemSnapshot(copyOf(offerId, 3)).deleted(Boolean.FALSE).build();
    }

    private static AuctionItemSnapshot copyOf(Long offerId, int charges) {
        if (offerId == LIFE) {
            return AuctionItemSnapshot.builder().itemName("Vida").itemType(ItemType.LIFE).livesGranted(1).build();
        }
        return AuctionItemSnapshot.builder().itemName("Escudo " + offerId).itemType(ItemType.SHIELD).charges(charges)
                .applicableChallenges(ChallengeApplicability.ALL).build();
    }

    private static ChestRequestDto request(List<ChestPrizeRequestDto> prizes, Long version) {
        return ChestRequestDto.builder().name("Cofre").coinPrice(100).prizes(prizes).version(version).build();
    }

    private static ChestPrizeRequestDto prize(Long offerId, ChestRarity rarity) {
        return new ChestPrizeRequestDto(ChestRewardKind.ITEM, offerId, null, rarity);
    }
}
