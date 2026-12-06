package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.chests.ChestResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestWarningDto;
import ar.edu.utn.frc.tup.p4.dtos.common.FieldErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.ChestEntity;
import ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity;
import ar.edu.utn.frc.tup.p4.exceptions.ChestInvalidParametersException;
import ar.edu.utn.frc.tup.p4.exceptions.ChestNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.mappers.ChestMapper;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRarity;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRewardKind;
import ar.edu.utn.frc.tup.p4.models.enums.ChestStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ChestWarningCode;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ChestListSpecification;
import ar.edu.utn.frc.tup.p4.repositories.ChestRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChestRewardRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;

import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
@ExtendWith(MockitoExtension.class)
@DisplayName("ChestQueryServiceImpl: professor detail and paged list of chests (US-12002 T06)")
class ChestQueryServiceImplTest {

    private static final String COURSE = "cohort-a";
    private static final String PROFESSOR = ar.edu.utn.frc.tup.p4.support.TestUsers.id("chest-professor");
    private static final Long CHEST_ID = 5L;
    private static final Sort NEWEST_FIRST = Sort.by(Sort.Direction.DESC, "updatedAt")
            .and(Sort.by(Sort.Direction.DESC, "id"));

    @Mock
    private ChestRepository chestRepository;

    @Mock
    private ChestRewardRepository rewardRepository;

    private ChestQueryServiceImpl service;

    @BeforeEach
    void setUp() {
        ChestRules rules = new ChestRules();
        service = new ChestQueryServiceImpl(chestRepository, rewardRepository, new ChestEvaluator(),
                new ChestMapper(rules));
    }

    @Nested
    @DisplayName("detail")
    class Detail {

        @Test
        void publishedChest_should_beRead_withPrizesProbabilitiesAndEvaluationWarnings() {
            ChestEntity chest = chest(CHEST_ID, ChestStatus.PUBLISHED, 3L);
            when(chestRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(ORG_A, CHEST_ID, COURSE)).thenReturn(Optional.of(chest));
            when(rewardRepository.findByOrganizationIdAndChestIdAndDeletedFalseOrderByPositionAscIdAsc(ORG_A, CHEST_ID))
                    .thenReturn(List.of(prize(11L, CHEST_ID, 0, ChestRarity.COMMON, 40),
                            prize(12L, CHEST_ID, 1, ChestRarity.RARE, 120)));

            ChestResponseDto response = service.detail(ORG_A, COURSE, CHEST_ID);

            assertThat(response.chestId()).isEqualTo(CHEST_ID);
            assertThat(response.status()).isEqualTo(ChestStatus.PUBLISHED);
            assertThat(response.version()).isEqualTo(3L);
            assertThat(response.prizes()).extracting(p -> p.prizeId()).containsExactly(11L, 12L);
            assertThat(response.prizes()).allSatisfy(p -> {
                assertThat(p.probability()).isNotNull();
                assertThat(p.suggestedRarity()).isNotNull();
            });
            assertThat(response.warnings()).extracting(ChestWarningDto::code)
                    .contains(ChestWarningCode.EMPTY_RARITY_WITH_WEIGHT)
                    .doesNotContain(ChestWarningCode.OFFER_SOLD_OUT);
            verify(chestRepository, never()).save(any());
            verify(chestRepository, never()).saveAndFlush(any());
            verify(rewardRepository, never()).saveAll(any());
        }

        @Test
        void chestOfAnotherCourseOrDeleted_should_beNotFound_withoutReadingPrizes() {
            when(chestRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(ORG_A, CHEST_ID, COURSE)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.detail(ORG_A, COURSE, CHEST_ID))
                    .isInstanceOf(ChestNotFoundException.class);

            verifyNoInteractions(rewardRepository);
        }
    }

    @Nested
    @DisplayName("list")
    class ListChests {

        private MockedStatic<ChestListSpecification> specs;

        @BeforeEach
        void openSpecs() {
            specs = Mockito.mockStatic(ChestListSpecification.class, Mockito.CALLS_REAL_METHODS);
        }

        @AfterEach
        void closeSpecs() {
            specs.close();
        }

        @Test
        void everyStatus_should_beListed_newestUpdateFirst_withOneQueryForThePrizes() {
            ChestEntity draft = chest(1L, ChestStatus.DRAFT, 0L);
            ChestEntity published = chest(2L, ChestStatus.PUBLISHED, 4L);
            stubPage(List.of(published, draft), 2);
            when(rewardRepository.findByOrganizationIdAndChestIdInAndDeletedFalseOrderByChestIdAscPositionAscIdAsc(eq(ORG_A), anyCollection()))
                    .thenReturn(List.of(prize(21L, 1L, 0, ChestRarity.COMMON, 40),
                            prize(31L, 2L, 0, ChestRarity.COMMON, 40), prize(32L, 2L, 1, ChestRarity.RARE, 120)));

            PageResponseDto<ChestResponseDto> page = service.list(ORG_A, COURSE, 0, 20, null, null);

            assertThat(page.content()).extracting(ChestResponseDto::chestId).containsExactly(2L, 1L);
            assertThat(page.content().get(0).prizes()).extracting(p -> p.prizeId()).containsExactly(31L, 32L);
            assertThat(page.content().get(1).prizes()).extracting(p -> p.prizeId()).containsExactly(21L);
            assertThat(page.content().get(0).version()).isEqualTo(4L);
            assertThat(page.page().totalElements()).isEqualTo(2);
            Pageable asked = askedPage(EnumSet.allOf(ChestStatus.class));
            assertThat(asked.getPageNumber()).isZero();
            assertThat(asked.getPageSize()).isEqualTo(20);
            assertThat(asked.getSort()).isEqualTo(NEWEST_FIRST);
            ArgumentCaptor<Collection<Long>> ids = idsCaptor();
            verify(rewardRepository).findByOrganizationIdAndChestIdInAndDeletedFalseOrderByChestIdAscPositionAscIdAsc(eq(ORG_A), ids.capture());
            assertThat(ids.getValue()).containsExactlyInAnyOrder(1L, 2L);
            verify(rewardRepository, never()).findByOrganizationIdAndChestIdAndDeletedFalseOrderByPositionAscIdAsc(eq(ORG_A), any());
        }

        @Test
        void status_should_filterTheListing() {
            stubPage(List.of(), 0);

            service.list(ORG_A, COURSE, 0, 20, "PUBLISHED", null);

            askedPage(EnumSet.of(ChestStatus.PUBLISHED));
        }

        @Test
        void emptyPage_should_notQueryPrizes() {
            stubPage(List.of(), 0);

            PageResponseDto<ChestResponseDto> page = service.list(ORG_A, COURSE, 3, 20, null, null);

            assertThat(page.content()).isEmpty();
            verifyNoInteractions(rewardRepository);
        }

        @Test
        void sizeAboveTheMaximum_should_beClampedTo100() {
            stubPage(List.of(), 0);

            service.list(ORG_A, COURSE, 0, 500, null, null);

            assertThat(askedPage(EnumSet.allOf(ChestStatus.class)).getPageSize()).isEqualTo(100);
        }

        @ParameterizedTest
        @CsvSource({
            "-1, 20, , page, VALIDATION_OUT_OF_RANGE",
            "0, 0, , size, VALIDATION_OUT_OF_RANGE",
            "0, 20, OPEN, status, VALIDATION_INVALID_VALUE",
            "0, 20, published, status, VALIDATION_INVALID_VALUE"
        })
        void invalidQuery_should_beAFieldError_andBeforeTheRepository(int page, int size, String status,
                                                                                   String field, MarketErrorCode code) {
            assertThatThrownBy(() -> service.list(ORG_A, COURSE, page, size, status, null))
                    .isInstanceOfSatisfying(ChestInvalidParametersException.class, ex ->
                            assertThat(ex.getErrors()).extracting(FieldErrorApi::getField, FieldErrorApi::getCode)
                                    .containsExactly(tuple(field, code)));

            verifyNoInteractions(chestRepository, rewardRepository);
        }

        @Test
        void pageWhoseOffsetExceedsAnInt_should_beAFieldError_insteadOfReachingTheRepository() {
            assertThatThrownBy(() -> service.list(ORG_A, COURSE, 21_474_837, 100, null, null))
                    .isInstanceOfSatisfying(ChestInvalidParametersException.class, ex ->
                            assertThat(ex.getErrors()).extracting(FieldErrorApi::getField, FieldErrorApi::getCode)
                                    .containsExactly(tuple("page", MarketErrorCode.VALIDATION_OUT_OF_RANGE)));
            assertThatThrownBy(() -> service.list(ORG_A, COURSE, Integer.MAX_VALUE, 500, null, null))
                    .isInstanceOf(ChestInvalidParametersException.class);

            verifyNoInteractions(chestRepository, rewardRepository);
        }

        @Test
        void lastPageWhoseOffsetFitsAnInt_should_reachTheRepository() {
            stubPage(List.of(), 0);

            service.list(ORG_A, COURSE, 21_474_836, 100, null, null);

            assertThat(askedPage(EnumSet.allOf(ChestStatus.class)).getOffset()).isEqualTo(2_147_483_600L);
        }

        @Test
        void search_should_reachTheSpecification_asReceived_withStatusAndPage() {
            stubPage(List.of(), 0);

            service.list(ORG_A, COURSE, 1, 10, "DRAFT", " Práctica ");

            Pageable asked = askedPage(EnumSet.of(ChestStatus.DRAFT), " Práctica ");
            assertThat(asked.getPageNumber()).isEqualTo(1);
            assertThat(asked.getPageSize()).isEqualTo(10);
            assertThat(asked.getSort()).isEqualTo(NEWEST_FIRST);
        }

        @Test
        void searchOf100Characters_withSpacesAround_should_beAccepted() {
            stubPage(List.of(), 0);
            String search = "  " + "a".repeat(100) + " \t";

            service.list(ORG_A, COURSE, 0, 20, null, search);

            askedPage(EnumSet.allOf(ChestStatus.class), search);
        }

        @Test
        void searchOf100Emojis_should_countOneCharacterEach() {
            stubPage(List.of(), 0);
            String search = "\uD83D\uDE00".repeat(100);

            service.list(ORG_A, COURSE, 0, 20, null, search);

            askedPage(EnumSet.allOf(ChestStatus.class), search);
        }

        @ParameterizedTest
        @CsvSource({"a, 101", "\uD83D\uDE00, 101", "ñ, 150"})
        void searchLongerThan100_should_beAFieldError_beforeTheRepository(String unit, int times) {
            assertThatThrownBy(() -> service.list(ORG_A, COURSE, 0, 20, "DRAFT", " " + unit.repeat(times) + " "))
                    .isInstanceOfSatisfying(ChestInvalidParametersException.class, ex ->
                            assertThat(ex.getErrors()).extracting(FieldErrorApi::getField, FieldErrorApi::getCode)
                                    .containsExactly(tuple("search", MarketErrorCode.VALIDATION_TOO_LONG)));

            verifyNoInteractions(chestRepository, rewardRepository);
        }

        @Test
        void earlierInvalidParameters_should_beReported_beforeTheSearch() {
            String tooLong = "a".repeat(101);

            assertThatThrownBy(() -> service.list(ORG_A, COURSE, -1, 20, null, tooLong))
                    .isInstanceOfSatisfying(ChestInvalidParametersException.class, ex ->
                            assertThat(ex.getErrors()).extracting(FieldErrorApi::getField).containsExactly("page"));
            assertThatThrownBy(() -> service.list(ORG_A, COURSE, 0, 20, "OPEN", tooLong))
                    .isInstanceOfSatisfying(ChestInvalidParametersException.class, ex ->
                            assertThat(ex.getErrors()).extracting(FieldErrorApi::getField).containsExactly("status"));
        }

        private void stubPage(List<ChestEntity> chests, long total) {
            when(chestRepository.findAll(anySpecification(), any(Pageable.class)))
                    .thenAnswer(inv -> new PageImpl<>(chests, inv.getArgument(1), total));
        }

        private Pageable askedPage(Collection<ChestStatus> statuses) {
            return askedPage(statuses, null);
        }

        private Pageable askedPage(Collection<ChestStatus> statuses, String search) {
            ArgumentCaptor<Specification<ChestEntity>> built = specCaptor();
            specs.verify(() -> ChestListSpecification.matching(eq(ORG_A), eq(COURSE),
                    argThat(asked -> asked.size() == statuses.size() && asked.containsAll(statuses)), eq(search)));
            ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
            verify(chestRepository).findAll(built.capture(), pageable.capture());
            verifyNoMoreInteractions(chestRepository);
            assertThat(built.getValue()).isNotNull();
            return pageable.getValue();
        }
    }

    @SuppressWarnings("unchecked")
    private static Specification<ChestEntity> anySpecification() {
        return any(Specification.class);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static ArgumentCaptor<Specification<ChestEntity>> specCaptor() {
        return (ArgumentCaptor) ArgumentCaptor.forClass(Specification.class);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static ArgumentCaptor<Collection<Long>> idsCaptor() {
        return (ArgumentCaptor) ArgumentCaptor.forClass(Collection.class);
    }

    private static ChestEntity chest(Long id, ChestStatus status, Long version) {
        return ChestEntity.builder().organizationId(ORG_A).id(id).courseId(COURSE).createdBy(PROFESSOR).name("Cofre " + id)
                .coinPrice(100).status(status).version(version).build();
    }

    private static ChestRewardEntity prize(Long id, Long chestId, int position, ChestRarity rarity, int value) {
        return ChestRewardEntity.builder().organizationId(ORG_A).id(id).chestId(chestId).rewardKind(ChestRewardKind.ITEM)
                .position(position).rarity(rarity).sourceOfferId(7L).itemValue(value)
                .itemSnapshot(AuctionItemSnapshot.builder().itemName("Escudo").itemType(ItemType.SHIELD).charges(3)
                        .applicableChallenges(ChallengeApplicability.ALL).build())
                .deleted(Boolean.FALSE).build();
    }
}
