package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.configs.GoalProperties;
import ar.edu.utn.frc.tup.p4.dtos.bank.HoldExpiryExtendRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalCreateRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalExternalBenefitDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalRewardItemDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalUpdateRequestDto;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.exceptions.GoalDurationExceededException;
import ar.edu.utn.frc.tup.p4.exceptions.GoalEditNotAllowedException;
import ar.edu.utn.frc.tup.p4.exceptions.GoalInvalidParametersException;
import ar.edu.utn.frc.tup.p4.exceptions.GoalNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.GoalNotOpenException;
import ar.edu.utn.frc.tup.p4.exceptions.RewardItemTypeNotAllowedException;
import ar.edu.utn.frc.tup.p4.mappers.GoalMapper;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.goals.GoalRewardItemSnapshot;
import ar.edu.utn.frc.tup.p4.repositories.GoalRepository;
import ar.edu.utn.frc.tup.p4.services.GoalClosureService;
import ar.edu.utn.frc.tup.p4.services.GoalNotificationPublisher;
import ar.edu.utn.frc.tup.p4.services.GoalSettlementTrigger;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings("PMD.ExcessivePublicCount")
class GoalManageServiceImplTest {

    private static final String COURSE_ID = "c-prog4-2026";
    private static final String PROFESSOR_ID = "prof-smith";
    private static final Long GOAL_ID = 42L;

    private static final Instant FIXED_INSTANT = Instant.parse("2026-10-16T12:00:00Z");
    private static final ZoneId ZONE = ZoneId.of("UTC");
    private static final LocalDateTime NOW = LocalDateTime.ofInstant(FIXED_INSTANT, ZONE);

    @Mock
    private GoalRepository goalRepository;

    @Mock
    private GoalRules goalRules;

    @Mock
    private GoalRewardItemResolver goalRewardItemResolver;

    @Mock
    private GoalSettlementTrigger goalSettlementTrigger;

    @Mock
    private GoalNotificationPublisher goalNotificationPublisher;

    @Mock
    private GoalMapper goalMapper;

    @Mock
    private BankHoldClient bankHoldClient;

    @Mock
    private GoalClosureService goalClosureService;

    private GoalProperties goalProperties;
    private Clock clock;
    private GoalManageServiceImpl service;

    @BeforeEach
    void setUp() {
        clock = Clock.fixed(FIXED_INSTANT, ZONE);
        goalProperties = new GoalProperties();
        service = new GoalManageServiceImpl(
                goalRepository,
                goalRules,
                goalRewardItemResolver,
                goalSettlementTrigger,
                goalNotificationPublisher,
                goalMapper,
                bankHoldClient,
                goalProperties,
                clock,
                goalClosureService
        );
    }

    @Nested
    @DisplayName("create goal tests")
    class CreateGoalTests {

        @Test
        @DisplayName("create creates draft goal with item reward successfully")
        void createDraftGoalWithItemRewardSuccessfully() {
            GoalRewardItemDto rewardItemDto = GoalRewardItemDto.builder()
                    .sourceOfferId(10L)
                    .build();

            GoalCreateRequestDto request = GoalCreateRequestDto.builder()
                    .title("Meta Item Draft")
                    .description("Descripcion meta draft")
                    .benefitType(GoalBenefitType.ITEM)
                    .rewardItem(rewardItemDto)
                    .targetAmount(new BigDecimal("1000.00"))
                    .contributionMode(GoalContributionMode.FREE)
                    .minContribution(new BigDecimal("50.00"))
                    .maxPerStudent(new BigDecimal("200.00"))
                    .closesAt(NOW.plusDays(30))
                    .onFailure(GoalFailurePolicy.REFUND)
                    .publish(false)
                    .build();

            GoalRewardItemSnapshot snapshot = GoalRewardItemSnapshot.builder()
                    .sourceOfferId(10L)
                    .itemType(ItemType.SHIELD)
                    .itemName("Escudo")
                    .itemDescription("Absorbe fallos")
                    .itemConfiguration("{\"charges\":2}")
                    .build();

            when(goalRewardItemResolver.resolve(TestOrganizations.ORG_A, COURSE_ID, rewardItemDto)).thenReturn(snapshot);
            when(goalRepository.save(any(GoalEntity.class))).thenAnswer(invocation -> {
                GoalEntity entity = invocation.getArgument(0);
                entity.setId(GOAL_ID);
                return entity;
            });
            when(goalMapper.toDto(any(GoalEntity.class))).thenReturn(GoalResponseDto.builder()
                    .goalId(GOAL_ID)
                    .title("Meta Item Draft")
                    .status(GoalStatus.DRAFT)
                    .build());

            GoalResponseDto result = service.create(TestOrganizations.ORG_A, COURSE_ID, PROFESSOR_ID, request);

            assertThat(result).isNotNull();
            assertThat(result.goalId()).isEqualTo(GOAL_ID);
            verify(goalRules).validateCreate(request);
            verify(goalRewardItemResolver).resolve(TestOrganizations.ORG_A, COURSE_ID, rewardItemDto);

            ArgumentCaptor<GoalEntity> captor = ArgumentCaptor.forClass(GoalEntity.class);
            verify(goalRepository).save(captor.capture());
            GoalEntity saved = captor.getValue();
            assertThat(saved.getCourseId()).isEqualTo(COURSE_ID);
            assertThat(saved.getProfessorId()).isEqualTo(PROFESSOR_ID);
            assertThat(saved.getTitle()).isEqualTo("Meta Item Draft");
            assertThat(saved.getStatus()).isEqualTo(GoalStatus.DRAFT);
            assertThat(saved.getPublishedAt()).isNull();
            assertThat(saved.getItemType()).isEqualTo(ItemType.SHIELD);
            assertThat(saved.getSourceOfferId()).isEqualTo(10L);
            assertThat(saved.getGoalRef()).isNotNull();
            assertThat(saved.getDeleted()).isFalse();
            assertThat(saved.getCommittedAmount()).isEqualByComparingTo(BigDecimal.ZERO);
            assertThat(saved.getConfirmedAmount()).isEqualByComparingTo(BigDecimal.ZERO);
            assertThat(saved.getContributorsCount()).isEqualTo(0);
            verify(goalNotificationPublisher, never()).goalPublished(any());
        }

        @Test
        @DisplayName("create with publish=true directly publishes goal to OPEN status")
        void createWithPublishTruePublishesDirectlyToOpen() {
            GoalExternalBenefitDto externalBenefit = GoalExternalBenefitDto.builder()
                    .title("Puntos examen")
                    .description("1 punto extra")
                    .icon("chest-coins")
                    .build();

            GoalCreateRequestDto request = GoalCreateRequestDto.builder()
                    .title("Meta Publicada Directa")
                    .benefitType(GoalBenefitType.EXTERNAL)
                    .externalBenefit(externalBenefit)
                    .targetAmount(new BigDecimal("500.00"))
                    .contributionMode(GoalContributionMode.FIXED)
                    .fixedAmount(new BigDecimal("100.00"))
                    .closesAt(NOW.plusDays(15))
                    .publish(true)
                    .build();

            when(goalRepository.save(any(GoalEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
            when(goalMapper.toDto(any(GoalEntity.class))).thenReturn(GoalResponseDto.builder()
                    .status(GoalStatus.OPEN)
                    .build());

            service.create(TestOrganizations.ORG_A, COURSE_ID, PROFESSOR_ID, request);

            ArgumentCaptor<GoalEntity> captor = ArgumentCaptor.forClass(GoalEntity.class);
            verify(goalRepository).save(captor.capture());
            GoalEntity saved = captor.getValue();
            assertThat(saved.getStatus()).isEqualTo(GoalStatus.OPEN);
            assertThat(saved.getPublishedAt()).isEqualTo(NOW);
            assertThat(saved.getExternalBenefitTitle()).isEqualTo("Puntos examen");
            assertThat(saved.getExternalBenefitDescription()).isEqualTo("1 punto extra");
            assertThat(saved.getExternalBenefitIcon()).isEqualTo("chest-coins");
            assertThat(saved.getFixedAmount()).isEqualByComparingTo("100.00");
            verify(goalNotificationPublisher).goalPublished(saved);
        }

        @Test
        @DisplayName("create rejects blank courseId or professorId or null dto")
        void createRejectsBlankArguments() {
            GoalCreateRequestDto request = GoalCreateRequestDto.builder()
                    .title("Meta")
                    .benefitType(GoalBenefitType.EXTERNAL)
                    .targetAmount(BigDecimal.TEN)
                    .contributionMode(GoalContributionMode.FREE)
                    .closesAt(NOW.plusDays(1))
                    .build();

            assertThatThrownBy(() -> service.create(TestOrganizations.ORG_A, null, PROFESSOR_ID, request))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> service.create(TestOrganizations.ORG_A, "   ", PROFESSOR_ID, request))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> service.create(TestOrganizations.ORG_A, COURSE_ID, null, request))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> service.create(TestOrganizations.ORG_A, COURSE_ID, "", request))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> service.create(TestOrganizations.ORG_A, COURSE_ID, PROFESSOR_ID, null))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("create propagates validation errors from GoalRules")
        void createPropagatesGoalRulesExceptions() {
            GoalCreateRequestDto request = GoalCreateRequestDto.builder()
                    .title("Meta")
                    .benefitType(GoalBenefitType.EXTERNAL)
                    .targetAmount(BigDecimal.TEN)
                    .contributionMode(GoalContributionMode.FREE)
                    .closesAt(NOW.plusDays(1))
                    .build();

            doThrow(new GoalInvalidParametersException("closes_at", "Fecha inválida"))
                    .when(goalRules).validateCreate(request);

            assertThatThrownBy(() -> service.create(TestOrganizations.ORG_A, COURSE_ID, PROFESSOR_ID, request))
                    .isInstanceOf(GoalInvalidParametersException.class);
            verify(goalRepository, never()).save(any());
        }

        @Test
        @DisplayName("create propagates reward item type restriction from resolver")
        void createPropagatesRewardItemTypeNotAllowedException() {
            GoalRewardItemDto rewardDto = GoalRewardItemDto.builder().sourceOfferId(1L).build();
            GoalCreateRequestDto request = GoalCreateRequestDto.builder()
                    .title("Meta Life")
                    .benefitType(GoalBenefitType.ITEM)
                    .rewardItem(rewardDto)
                    .targetAmount(BigDecimal.TEN)
                    .contributionMode(GoalContributionMode.FREE)
                    .closesAt(NOW.plusDays(1))
                    .build();

            when(goalRewardItemResolver.resolve(TestOrganizations.ORG_A, COURSE_ID, rewardDto))
                    .thenThrow(new RewardItemTypeNotAllowedException("reward_item", "LIFE prohibido"));

            assertThatThrownBy(() -> service.create(TestOrganizations.ORG_A, COURSE_ID, PROFESSOR_ID, request))
                    .isInstanceOf(RewardItemTypeNotAllowedException.class);
            verify(goalRepository, never()).save(any());
        }
    }

    @Nested
    @DisplayName("publish goal tests")
    class PublishGoalTests {

        @Test
        @DisplayName("publish transitions DRAFT goal to OPEN and records publishedAt")
        void publishTransitionsDraftToOpen() {
            GoalEntity draft = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                    .id(GOAL_ID)
                    .courseId(COURSE_ID)
                    .status(GoalStatus.DRAFT)
                    .closesAt(NOW.plusDays(10))
                    .deleted(false)
                    .build();

            when(goalRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, GOAL_ID, COURSE_ID))
                    .thenReturn(Optional.of(draft));
            when(goalRepository.save(draft)).thenReturn(draft);
            when(goalMapper.toDto(draft)).thenReturn(GoalResponseDto.builder()
                    .goalId(GOAL_ID)
                    .status(GoalStatus.OPEN)
                    .build());

            GoalResponseDto result = service.publish(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID);

            assertThat(result.status()).isEqualTo(GoalStatus.OPEN);
            assertThat(draft.getStatus()).isEqualTo(GoalStatus.OPEN);
            assertThat(draft.getPublishedAt()).isEqualTo(NOW);
            verify(goalRules).validatePublication(draft, NOW);
            verify(goalRepository).save(draft);
            verify(goalNotificationPublisher).goalPublished(draft);
        }

        @Test
        @DisplayName("publish throws GoalNotFoundException when goal does not exist")
        void publishThrowsGoalNotFoundWhenMissing() {
            when(goalRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, GOAL_ID, COURSE_ID))
                    .thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.publish(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID))
                    .isInstanceOf(GoalNotFoundException.class)
                    .hasMessageContaining("no existe");
        }

        @Test
        @DisplayName("publish throws GoalEditNotAllowedException when goal is not in DRAFT")
        void publishThrowsGoalEditNotAllowedWhenNotDraft() {
            GoalEntity openGoal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                    .id(GOAL_ID)
                    .courseId(COURSE_ID)
                    .status(GoalStatus.OPEN)
                    .deleted(false)
                    .build();

            when(goalRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, GOAL_ID, COURSE_ID))
                    .thenReturn(Optional.of(openGoal));

            assertThatThrownBy(() -> service.publish(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID))
                    .isInstanceOf(GoalEditNotAllowedException.class)
                    .hasMessageContaining("Solo se pueden publicar metas en estado borrador");
            verify(goalRepository, never()).save(any());
        }

        @Test
        @DisplayName("publish propagates duration exceeded from GoalRules")
        void publishPropagatesDurationExceeded() {
            GoalEntity draft = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                    .id(GOAL_ID)
                    .courseId(COURSE_ID)
                    .status(GoalStatus.DRAFT)
                    .closesAt(NOW.plusMonths(3))
                    .deleted(false)
                    .build();

            when(goalRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, GOAL_ID, COURSE_ID))
                    .thenReturn(Optional.of(draft));
            doThrow(new GoalDurationExceededException("closes_at", "Supera duración máxima"))
                    .when(goalRules).validatePublication(draft, NOW);

            assertThatThrownBy(() -> service.publish(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID))
                    .isInstanceOf(GoalDurationExceededException.class);
            verify(goalRepository, never()).save(any());
        }
    }

    @Nested
    @DisplayName("discard goal tests")
    class DiscardGoalTests {

        @Test
        @DisplayName("discard marks DRAFT goal as deleted")
        void discardMarksDraftGoalAsDeleted() {
            GoalEntity draft = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                    .id(GOAL_ID)
                    .courseId(COURSE_ID)
                    .status(GoalStatus.DRAFT)
                    .deleted(false)
                    .build();

            when(goalRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, GOAL_ID, COURSE_ID))
                    .thenReturn(Optional.of(draft));

            service.discard(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID);

            assertThat(draft.getDeleted()).isTrue();
            verify(goalRepository).save(draft);
        }

        @Test
        @DisplayName("discard throws GoalNotFoundException when goal missing or foreign")
        void discardThrowsGoalNotFoundWhenMissing() {
            when(goalRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, GOAL_ID, COURSE_ID))
                    .thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.discard(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID))
                    .isInstanceOf(GoalNotFoundException.class);
            verify(goalRepository, never()).save(any());
        }

        @Test
        @DisplayName("discard throws GoalEditNotAllowedException when goal is OPEN")
        void discardThrowsGoalEditNotAllowedWhenOpen() {
            GoalEntity openGoal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                    .id(GOAL_ID)
                    .courseId(COURSE_ID)
                    .status(GoalStatus.OPEN)
                    .deleted(false)
                    .build();

            when(goalRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, GOAL_ID, COURSE_ID))
                    .thenReturn(Optional.of(openGoal));

            assertThatThrownBy(() -> service.discard(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID))
                    .isInstanceOf(GoalEditNotAllowedException.class)
                    .hasMessageContaining("Solo se pueden descartar metas en estado borrador");
            verify(goalRepository, never()).save(any());
        }

        @Test
        @DisplayName("discard throws GoalEditNotAllowedException when goal is in terminal state")
        void discardThrowsGoalEditNotAllowedWhenSettlingOrCancelled() {
            GoalEntity settlingGoal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                    .id(GOAL_ID)
                    .courseId(COURSE_ID)
                    .status(GoalStatus.SETTLING)
                    .deleted(false)
                    .build();

            when(goalRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, GOAL_ID, COURSE_ID))
                    .thenReturn(Optional.of(settlingGoal));

            assertThatThrownBy(() -> service.discard(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID))
                    .isInstanceOf(GoalEditNotAllowedException.class);
            verify(goalRepository, never()).save(any());
        }
    }

    @Nested
    @DisplayName("update goal without contributions (DRAFT or OPEN with committed=0)")
    class UpdateWithoutContributionsTests {

        @Test
        @DisplayName("update edits all fields and revalidates in DRAFT")
        void updateEditsAllFieldsInDraft() {
            GoalEntity draft = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                    .id(GOAL_ID)
                    .courseId(COURSE_ID)
                    .status(GoalStatus.DRAFT)
                    .title("Titulo Viejo")
                    .description("Desc Vieja")
                    .benefitType(GoalBenefitType.EXTERNAL)
                    .externalBenefitTitle("Beneficio Viejo")
                    .externalBenefitIcon("fire")
                    .targetAmount(new BigDecimal("100.00"))
                    .contributionMode(GoalContributionMode.FREE)
                    .minContribution(new BigDecimal("10.00"))
                    .maxPerStudent(new BigDecimal("50.00"))
                    .closesAt(NOW.plusDays(5))
                    .onFailure(GoalFailurePolicy.REFUND)
                    .committedAmount(BigDecimal.ZERO)
                    .confirmedAmount(BigDecimal.ZERO)
                    .deleted(false)
                    .build();

            when(goalRepository.findByIdAndCourseIdAndDeletedFalseForUpdate(TestOrganizations.ORG_A, GOAL_ID, COURSE_ID))
                    .thenReturn(Optional.of(draft));
            when(goalRepository.save(draft)).thenReturn(draft);
            when(goalMapper.toDto(draft)).thenReturn(GoalResponseDto.builder()
                    .goalId(GOAL_ID)
                    .title("Titulo Nuevo")
                    .build());

            GoalRewardItemDto newRewardItem = GoalRewardItemDto.builder().sourceOfferId(20L).build();
            GoalRewardItemSnapshot snapshot = GoalRewardItemSnapshot.builder()
                    .sourceOfferId(20L)
                    .itemType(ItemType.SHIELD)
                    .itemName("Escudo Nuevo")
                    .build();
            when(goalRewardItemResolver.resolve(TestOrganizations.ORG_A, COURSE_ID, newRewardItem)).thenReturn(snapshot);

            LocalDateTime newClosesAt = NOW.plusDays(25);
            GoalUpdateRequestDto updateDto = GoalUpdateRequestDto.builder()
                    .title("Titulo Nuevo")
                    .description("Desc Nueva")
                    .benefitType(GoalBenefitType.ITEM)
                    .rewardItem(newRewardItem)
                    .targetAmount(new BigDecimal("300.00"))
                    .contributionMode(GoalContributionMode.FIXED)
                    .fixedAmount(new BigDecimal("50.00"))
                    .closesAt(newClosesAt)
                    .onFailure(GoalFailurePolicy.FORFEIT)
                    .build();

            GoalResponseDto response = service.update(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, updateDto);

            assertThat(response).isNotNull();
            assertThat(draft.getTitle()).isEqualTo("Titulo Nuevo");
            assertThat(draft.getDescription()).isEqualTo("Desc Nueva");
            assertThat(draft.getBenefitType()).isEqualTo(GoalBenefitType.ITEM);
            assertThat(draft.getItemType()).isEqualTo(ItemType.SHIELD);
            assertThat(draft.getItemName()).isEqualTo("Escudo Nuevo");
            assertThat(draft.getExternalBenefitTitle()).isNull();
            assertThat(draft.getExternalBenefitIcon()).isNull();
            assertThat(draft.getTargetAmount()).isEqualByComparingTo("300.00");
            assertThat(draft.getContributionMode()).isEqualTo(GoalContributionMode.FIXED);
            assertThat(draft.getFixedAmount()).isEqualByComparingTo("50.00");
            assertThat(draft.getMinContribution()).isNull();
            assertThat(draft.getMaxPerStudent()).isNull();
            assertThat(draft.getClosesAt()).isEqualTo(newClosesAt);
            assertThat(draft.getOnFailure()).isEqualTo(GoalFailurePolicy.FORFEIT);

            verify(goalRules).validateContributionParameters(
                    GoalContributionMode.FIXED, new BigDecimal("300.00"), null, null, new BigDecimal("50.00"));
            verify(goalRules).validateClosesAt(eq(newClosesAt), any());
            verify(goalRepository).save(draft);
            verify(goalNotificationPublisher, never()).goalPublished(any());
        }

        @Test
        @DisplayName("update with publish=true on DRAFT publishes the goal")
        void updateWithPublishTruePublishesDraft() {
            GoalEntity draft = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                    .id(GOAL_ID)
                    .courseId(COURSE_ID)
                    .status(GoalStatus.DRAFT)
                    .closesAt(NOW.plusDays(10))
                    .committedAmount(BigDecimal.ZERO)
                    .deleted(false)
                    .build();

            when(goalRepository.findByIdAndCourseIdAndDeletedFalseForUpdate(TestOrganizations.ORG_A, GOAL_ID, COURSE_ID))
                    .thenReturn(Optional.of(draft));
            when(goalRepository.save(draft)).thenReturn(draft);
            when(goalMapper.toDto(draft)).thenReturn(GoalResponseDto.builder()
                    .goalId(GOAL_ID)
                    .status(GoalStatus.OPEN)
                    .build());

            GoalUpdateRequestDto updateDto = GoalUpdateRequestDto.builder()
                    .title("Publicar ahora")
                    .publish(true)
                    .build();

            service.update(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, updateDto);

            assertThat(draft.getStatus()).isEqualTo(GoalStatus.OPEN);
            assertThat(draft.getPublishedAt()).isEqualTo(NOW);
            verify(goalRules).validatePublication(draft, NOW);
            verify(goalNotificationPublisher).goalPublished(draft);
        }

        @Test
        @DisplayName("update OPEN goal with committed=0 allows full editing")
        void updateOpenGoalWithoutContributionsAllowsFullEditing() {
            GoalEntity openGoal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                    .id(GOAL_ID)
                    .courseId(COURSE_ID)
                    .status(GoalStatus.OPEN)
                    .targetAmount(new BigDecimal("1000.00"))
                    .contributionMode(GoalContributionMode.FIXED)
                    .fixedAmount(new BigDecimal("100.00"))
                    .committedAmount(BigDecimal.ZERO)
                    .confirmedAmount(BigDecimal.ZERO)
                    .closesAt(NOW.plusDays(10))
                    .publishedAt(NOW.minusDays(1))
                    .deleted(false)
                    .build();

            when(goalRepository.findByIdAndCourseIdAndDeletedFalseForUpdate(TestOrganizations.ORG_A, GOAL_ID, COURSE_ID))
                    .thenReturn(Optional.of(openGoal));
            when(goalRepository.save(openGoal)).thenReturn(openGoal);

            GoalUpdateRequestDto updateDto = GoalUpdateRequestDto.builder()
                    .contributionMode(GoalContributionMode.FREE)
                    .minContribution(new BigDecimal("10.00"))
                    .maxPerStudent(new BigDecimal("200.00"))
                    .targetAmount(new BigDecimal("800.00"))
                    .build();

            service.update(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, updateDto);

            assertThat(openGoal.getContributionMode()).isEqualTo(GoalContributionMode.FREE);
            assertThat(openGoal.getFixedAmount()).isNull();
            assertThat(openGoal.getTargetAmount()).isEqualByComparingTo("800.00");
            assertThat(openGoal.getMinContribution()).isEqualByComparingTo("10.00");
            assertThat(openGoal.getMaxPerStudent()).isEqualByComparingTo("200.00");
            verify(goalNotificationPublisher, never()).goalPublished(any());
        }

        @Test
        @DisplayName("update OPEN goal without contributions extending closesAt resets closingSoonNotifiedAt")
        void updateOpenGoalWithoutContributionsExtendingClosesAtResetsNotifiedAt() {
            LocalDateTime originalClosesAt = NOW.plusDays(1);
            LocalDateTime newClosesAt = NOW.plusDays(10);
            LocalDateTime notifiedAt = NOW.minusHours(2);

            GoalEntity openGoal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                    .id(GOAL_ID)
                    .courseId(COURSE_ID)
                    .status(GoalStatus.OPEN)
                    .committedAmount(BigDecimal.ZERO)
                    .confirmedAmount(BigDecimal.ZERO)
                    .closesAt(originalClosesAt)
                    .closingSoonNotifiedAt(notifiedAt)
                    .publishedAt(NOW.minusDays(5))
                    .deleted(false)
                    .build();

            when(goalRepository.findByIdAndCourseIdAndDeletedFalseForUpdate(TestOrganizations.ORG_A, GOAL_ID, COURSE_ID))
                    .thenReturn(Optional.of(openGoal));
            when(goalRepository.save(openGoal)).thenReturn(openGoal);

            GoalUpdateRequestDto updateDto = GoalUpdateRequestDto.builder()
                    .closesAt(newClosesAt)
                    .build();

            service.update(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, updateDto);

            assertThat(openGoal.getClosesAt()).isEqualTo(newClosesAt);
            assertThat(openGoal.getClosingSoonNotifiedAt()).isNull();
            verify(goalRules).validateClosesAt(eq(newClosesAt), any());
        }

        @Test
        @DisplayName("update OPEN goal without contributions shortening closesAt preserves closingSoonNotifiedAt")
        void updateOpenGoalWithoutContributionsShorteningClosesAtPreservesNotifiedAt() {
            LocalDateTime originalClosesAt = NOW.plusDays(5);
            LocalDateTime newClosesAt = NOW.plusDays(2);
            LocalDateTime notifiedAt = NOW.minusHours(2);

            GoalEntity openGoal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                    .id(GOAL_ID)
                    .courseId(COURSE_ID)
                    .status(GoalStatus.OPEN)
                    .committedAmount(BigDecimal.ZERO)
                    .confirmedAmount(BigDecimal.ZERO)
                    .closesAt(originalClosesAt)
                    .closingSoonNotifiedAt(notifiedAt)
                    .publishedAt(NOW.minusDays(5))
                    .deleted(false)
                    .build();

            when(goalRepository.findByIdAndCourseIdAndDeletedFalseForUpdate(TestOrganizations.ORG_A, GOAL_ID, COURSE_ID))
                    .thenReturn(Optional.of(openGoal));
            when(goalRepository.save(openGoal)).thenReturn(openGoal);

            GoalUpdateRequestDto updateDto = GoalUpdateRequestDto.builder()
                    .closesAt(newClosesAt)
                    .build();

            service.update(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, updateDto);

            assertThat(openGoal.getClosesAt()).isEqualTo(newClosesAt);
            assertThat(openGoal.getClosingSoonNotifiedAt()).isEqualTo(notifiedAt);
            verify(goalRules).validateClosesAt(eq(newClosesAt), any());
        }

        @Test
        @DisplayName("update throws GoalEditNotAllowedException on non-editable states")
        void updateThrowsGoalEditNotAllowedOnTerminalStates() {
            for (GoalStatus status : new GoalStatus[]{
                    GoalStatus.SETTLING, GoalStatus.FUNDED, GoalStatus.FORFEITING,
                    GoalStatus.FAILED, GoalStatus.CANCELLED}) {
                GoalEntity entity = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                        .id(GOAL_ID)
                        .courseId(COURSE_ID)
                        .status(status)
                        .deleted(false)
                        .build();

                when(goalRepository.findByIdAndCourseIdAndDeletedFalseForUpdate(TestOrganizations.ORG_A, GOAL_ID, COURSE_ID))
                        .thenReturn(Optional.of(entity));

                GoalUpdateRequestDto dto = GoalUpdateRequestDto.builder().title("Nuevo").build();
                assertThatThrownBy(() -> service.update(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, dto))
                        .isInstanceOf(GoalEditNotAllowedException.class);
            }
        }

        @Test
        @DisplayName("update throws GoalEditNotAllowedException when committedAmount is 0 and extension is pending")
        void updateOpenWithoutContributionsThrowsGoalEditNotAllowedWhenExtensionPending() {
            LocalDateTime originalClosesAt = NOW.plusDays(10);
            LocalDateTime pendingClosesAt = NOW.plusDays(20);
            GoalEntity openGoal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                    .id(GOAL_ID)
                    .courseId(COURSE_ID)
                    .status(GoalStatus.OPEN)
                    .targetAmount(new BigDecimal("1000.00"))
                    .contributionMode(GoalContributionMode.FREE)
                    .committedAmount(BigDecimal.ZERO)
                    .confirmedAmount(BigDecimal.ZERO)
                    .closesAt(originalClosesAt)
                    .pendingClosesAt(pendingClosesAt)
                    .publishedAt(NOW.minusDays(1))
                    .deleted(false)
                    .build();

            when(goalRepository.findByIdAndCourseIdAndDeletedFalseForUpdate(TestOrganizations.ORG_A, GOAL_ID, COURSE_ID))
                    .thenReturn(Optional.of(openGoal));

            GoalUpdateRequestDto updateDto = GoalUpdateRequestDto.builder()
                    .closesAt(NOW.plusDays(30))
                    .build();

            assertThatThrownBy(() -> service.update(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, updateDto))
                    .isInstanceOf(GoalEditNotAllowedException.class)
                    .hasMessageContaining("Ya existe una extensión de fecha de cierre pendiente para esta meta.");

            assertThat(openGoal.getClosesAt()).isEqualTo(originalClosesAt);
            assertThat(openGoal.getPendingClosesAt()).isEqualTo(pendingClosesAt);
            verify(goalRepository, never()).save(any());
            verifyNoInteractions(bankHoldClient);
        }

        @Test
        @DisplayName("update throws GoalNotFoundException when goal does not exist")
        void updateThrowsGoalNotFoundWhenMissing() {
            when(goalRepository.findByIdAndCourseIdAndDeletedFalseForUpdate(TestOrganizations.ORG_A, GOAL_ID, COURSE_ID))
                    .thenReturn(Optional.empty());

            GoalUpdateRequestDto dto = GoalUpdateRequestDto.builder().title("Nuevo").build();
            assertThatThrownBy(() -> service.update(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, dto))
                    .isInstanceOf(GoalNotFoundException.class);
            verify(goalRepository, never()).save(any());
        }
    }

    @Nested
    @DisplayName("update goal with contributions (D12 student protection)")
    class UpdateWithContributionsTests {

        private GoalEntity openWithContributions;

        @BeforeEach
        void initOpenGoalWithContributions() {
            openWithContributions = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                    .id(GOAL_ID)
                    .courseId(COURSE_ID)
                    .status(GoalStatus.OPEN)
                    .title("Meta Abierta")
                    .description("Desc")
                    .benefitType(GoalBenefitType.ITEM)
                    .itemType(ItemType.SHIELD)
                    .targetAmount(new BigDecimal("1000.00"))
                    .committedAmount(new BigDecimal("300.00"))
                    .confirmedAmount(new BigDecimal("200.00"))
                    .contributionMode(GoalContributionMode.FREE)
                    .minContribution(new BigDecimal("50.00"))
                    .maxPerStudent(new BigDecimal("200.00"))
                    .closesAt(NOW.plusDays(20))
                    .publishedAt(NOW.minusDays(5))
                    .onFailure(GoalFailurePolicy.FORFEIT)
                    .deleted(false)
                    .build();

            when(goalRepository.findByIdAndCourseIdAndDeletedFalseForUpdate(TestOrganizations.ORG_A, GOAL_ID, COURSE_ID))
                    .thenReturn(Optional.of(openWithContributions));
        }

        @Test
        @DisplayName("D12: title and description are freely editable")
        void titleAndDescriptionAreFreelyEditable() {
            GoalUpdateRequestDto dto = GoalUpdateRequestDto.builder()
                    .title("Nuevo Titulo Libre")
                    .description("Nueva Descripcion Libre")
                    .build();

            service.update(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, dto);

            assertThat(openWithContributions.getTitle()).isEqualTo("Nuevo Titulo Libre");
            assertThat(openWithContributions.getDescription()).isEqualTo("Nueva Descripcion Libre");
            verify(goalRepository).save(openWithContributions);
        }

        @Test
        @DisplayName("D12: target_amount lowered down to >= committed_amount is allowed")
        void loweringTargetAmountAboveCommittedIsAllowed() {
            GoalUpdateRequestDto dto = GoalUpdateRequestDto.builder()
                    .targetAmount(new BigDecimal("400.00"))
                    .build();

            service.update(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, dto);

            assertThat(openWithContributions.getTargetAmount()).isEqualByComparingTo("400.00");
            verify(goalSettlementTrigger, never()).onTargetReached(any());
        }

        @Test
        @DisplayName("D12: target_amount lowered down to exactly equal committed_amount is allowed")
        void loweringTargetAmountEqualToCommittedIsAllowed() {
            // committed is 300.00, confirmed is 200.00, target lowered to 300.00 (committed <= target)
            GoalUpdateRequestDto dto = GoalUpdateRequestDto.builder()
                    .targetAmount(new BigDecimal("300.00"))
                    .build();

            service.update(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, dto);

            assertThat(openWithContributions.getTargetAmount()).isEqualByComparingTo("300.00");
            verify(goalSettlementTrigger, never()).onTargetReached(any());
        }

        @Test
        @DisplayName("D12: lowering target_amount to confirmed_amount triggers settlement hook")
        void loweringTargetAmountToConfirmedAmountTriggersSettlement() {
            // committed is 300, confirmed is 200.
            // If target is lowered to 200, but wait: target cannot be below committed!
            // So if committed == confirmed == 200:
            openWithContributions.setCommittedAmount(new BigDecimal("200.00"));
            openWithContributions.setConfirmedAmount(new BigDecimal("200.00"));

            GoalUpdateRequestDto dto = GoalUpdateRequestDto.builder()
                    .targetAmount(new BigDecimal("200.00"))
                    .build();

            service.update(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, dto);

            assertThat(openWithContributions.getTargetAmount()).isEqualByComparingTo("200.00");
            verify(goalSettlementTrigger).onTargetReached(openWithContributions);
            verify(goalRepository).findByIdAndCourseIdAndDeletedFalseForUpdate(TestOrganizations.ORG_A, GOAL_ID, COURSE_ID);
            verify(goalRepository, never()).findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(any(), any(), any());
        }

        @Test
        @DisplayName("D12: raising target_amount is rejected with 409 goal-edit-not-allowed")
        void raisingTargetAmountThrowsGoalEditNotAllowed() {
            GoalUpdateRequestDto dto = GoalUpdateRequestDto.builder()
                    .targetAmount(new BigDecimal("1200.00"))
                    .build();

            assertThatThrownBy(() -> service.update(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, dto))
                    .isInstanceOf(GoalEditNotAllowedException.class)
                    .hasMessageContaining("solo puede reducirse");
            verify(goalRepository, never()).save(any());
        }

        @Test
        @DisplayName("D12: lowering target_amount below committed_amount is rejected with 409")
        void loweringTargetAmountBelowCommittedThrowsGoalEditNotAllowed() {
            // committed is 300.00, lowering to 200.00 must be rejected (BDD scenario 2)
            GoalUpdateRequestDto dto = GoalUpdateRequestDto.builder()
                    .targetAmount(new BigDecimal("200.00"))
                    .build();

            assertThatThrownBy(() -> service.update(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, dto))
                    .isInstanceOf(GoalEditNotAllowedException.class)
                    .hasMessageContaining("no puede ser inferior al monto comprometido");
            verify(goalRepository, never()).save(any());
        }

        @Test
        @DisplayName("D12: lowering min_contribution is allowed")
        void loweringMinContributionIsAllowed() {
            GoalUpdateRequestDto dto = GoalUpdateRequestDto.builder()
                    .minContribution(new BigDecimal("25.00"))
                    .build();

            service.update(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, dto);

            assertThat(openWithContributions.getMinContribution()).isEqualByComparingTo("25.00");
        }

        @Test
        @DisplayName("D12: raising min_contribution is rejected with 409 goal-edit-not-allowed")
        void raisingMinContributionThrowsGoalEditNotAllowed() {
            GoalUpdateRequestDto dto = GoalUpdateRequestDto.builder()
                    .minContribution(new BigDecimal("80.00"))
                    .build();

            assertThatThrownBy(() -> service.update(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, dto))
                    .isInstanceOf(GoalEditNotAllowedException.class)
                    .hasMessageContaining("solo puede reducirse");
            verify(goalRepository, never()).save(any());
        }

        @Test
        @DisplayName("D12: adding min_contribution when goal had none is rejected with 409")
        void addingMinContributionWhenNullThrowsGoalEditNotAllowed() {
            openWithContributions.setMinContribution(null);

            GoalUpdateRequestDto dto = GoalUpdateRequestDto.builder()
                    .minContribution(new BigDecimal("20.00"))
                    .build();

            assertThatThrownBy(() -> service.update(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, dto))
                    .isInstanceOf(GoalEditNotAllowedException.class)
                    .hasMessageContaining("No se puede agregar un aporte mínimo");
        }

        @Test
        @DisplayName("D12: increasing max_per_student is allowed")
        void increasingMaxPerStudentIsAllowed() {
            GoalUpdateRequestDto dto = GoalUpdateRequestDto.builder()
                    .maxPerStudent(new BigDecimal("350.00"))
                    .build();

            service.update(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, dto);

            assertThat(openWithContributions.getMaxPerStudent()).isEqualByComparingTo("350.00");
        }

        @Test
        @DisplayName("D12: decreasing max_per_student is rejected with 409 goal-edit-not-allowed")
        void decreasingMaxPerStudentThrowsGoalEditNotAllowed() {
            GoalUpdateRequestDto dto = GoalUpdateRequestDto.builder()
                    .maxPerStudent(new BigDecimal("150.00"))
                    .build();

            assertThatThrownBy(() -> service.update(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, dto))
                    .isInstanceOf(GoalEditNotAllowedException.class)
                    .hasMessageContaining("solo puede aumentarse");
            verify(goalRepository, never()).save(any());
        }

        @Test
        @DisplayName("D12: adding max_per_student when goal was uncapped is rejected with 409")
        void addingMaxPerStudentWhenUncappedThrowsGoalEditNotAllowed() {
            openWithContributions.setMaxPerStudent(null);

            GoalUpdateRequestDto dto = GoalUpdateRequestDto.builder()
                    .maxPerStudent(new BigDecimal("300.00"))
                    .build();

            assertThatThrownBy(() -> service.update(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, dto))
                    .isInstanceOf(GoalEditNotAllowedException.class)
                    .hasMessageContaining("No se puede restringir el tope");
        }

        @Test
        @DisplayName("D12: changing on_failure from FORFEIT to REFUND is allowed")
        void changingOnFailureFromForfeitToRefundIsAllowed() {
            openWithContributions.setOnFailure(GoalFailurePolicy.FORFEIT);

            GoalUpdateRequestDto dto = GoalUpdateRequestDto.builder()
                    .onFailure(GoalFailurePolicy.REFUND)
                    .build();

            service.update(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, dto);

            assertThat(openWithContributions.getOnFailure()).isEqualTo(GoalFailurePolicy.REFUND);
        }

        @Test
        @DisplayName("D12: changing on_failure from REFUND to FORFEIT is rejected with 409")
        void changingOnFailureFromRefundToForfeitThrowsGoalEditNotAllowed() {
            openWithContributions.setOnFailure(GoalFailurePolicy.REFUND);

            GoalUpdateRequestDto dto = GoalUpdateRequestDto.builder()
                    .onFailure(GoalFailurePolicy.FORFEIT)
                    .build();

            assertThatThrownBy(() -> service.update(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, dto))
                    .isInstanceOf(GoalEditNotAllowedException.class)
                    .hasMessageContaining("solo puede modificarse de FORFEIT a REFUND");
        }

        @Test
        @DisplayName("D20: extending closes_at with contributions publishes extend command and sets pending extension")
        void extendingClosesAtWithContributionsPublishesCommandAndSetsPending() {
            LocalDateTime newClosesAt = openWithContributions.getClosesAt().plusWeeks(1);
            GoalUpdateRequestDto dto = GoalUpdateRequestDto.builder()
                    .closesAt(newClosesAt)
                    .build();

            when(goalRepository.save(openWithContributions)).thenReturn(openWithContributions);
            when(goalMapper.toDto(openWithContributions)).thenReturn(
                    GoalResponseDto.builder()
                            .goalId(GOAL_ID)
                            .pendingClosesAt(newClosesAt)
                            .build()
            );

            GoalResponseDto response = service.update(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, dto);

            assertThat(response).isNotNull();
            assertThat(response.pendingClosesAt()).isEqualTo(newClosesAt);
            assertThat(openWithContributions.getPendingClosesAt()).isEqualTo(newClosesAt);
            assertThat(openWithContributions.getPendingClosesAtRequestedAt()).isEqualTo(NOW);

            verify(goalRules).validateClosesAt(eq(newClosesAt), eq(openWithContributions.getPublishedAt()));

            ArgumentCaptor<HoldExpiryExtendRequestDto> requestCaptor =
                    ArgumentCaptor.forClass(HoldExpiryExtendRequestDto.class);
            ArgumentCaptor<SagaRouting> routingCaptor =
                    ArgumentCaptor.forClass(SagaRouting.class);

            verify(bankHoldClient).extendHoldsExpiry(routingCaptor.capture(), requestCaptor.capture());

            SagaRouting routing = routingCaptor.getValue();
            assertThat(routing.aggregateId()).isEqualTo(GOAL_ID);
            assertThat(routing.aggregateType()).isEqualTo("GOAL");

            HoldExpiryExtendRequestDto request = requestCaptor.getValue();
            assertThat(request.orderId()).isEqualTo(openWithContributions.bankOrderId());
            assertThat(request.courseId()).isEqualTo(COURSE_ID);

            Instant expectedExpiresAt = newClosesAt.plus(goalProperties.getHoldTtlMargin()).toInstant(ZoneOffset.UTC);
            assertThat(request.newExpiresAt()).isEqualTo(expectedExpiresAt);
        }

        @Test
        @DisplayName("D20: extending closes_at exceeding max duration throws GoalDurationExceededException (400)")
        void extendingClosesAtExceedingMaxDurationThrows400() {
            LocalDateTime exceedingClosesAt = openWithContributions.getClosesAt().plusMonths(3);
            GoalUpdateRequestDto dto = GoalUpdateRequestDto.builder()
                    .closesAt(exceedingClosesAt)
                    .build();

            doThrow(new GoalDurationExceededException("closes_at", "Supera duracion maxima", "P2M"))
                    .when(goalRules).validateClosesAt(eq(exceedingClosesAt), eq(openWithContributions.getPublishedAt()));

            assertThatThrownBy(() -> service.update(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, dto))
                    .isInstanceOf(GoalDurationExceededException.class);

            verify(bankHoldClient, never()).extendHoldsExpiry(any(), any());
            assertThat(openWithContributions.getPendingClosesAt()).isNull();
        }

        @Test
        @DisplayName("D20: setting closes_at earlier or equal to current closes_at throws GoalEditNotAllowedException (409)")
        void movingClosesAtEarlierOrEqualThrows409() {
            GoalUpdateRequestDto dtoEarlier = GoalUpdateRequestDto.builder()
                    .closesAt(openWithContributions.getClosesAt().minusDays(1))
                    .build();

            assertThatThrownBy(() -> service.update(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, dtoEarlier))
                    .isInstanceOf(GoalEditNotAllowedException.class)
                    .hasMessageContaining("No se puede modificar la fecha de cierre a una fecha anterior o igual");

            GoalUpdateRequestDto dtoEqual = GoalUpdateRequestDto.builder()
                    .closesAt(openWithContributions.getClosesAt())
                    .build();

            assertThatThrownBy(() -> service.update(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, dtoEqual))
                    .isInstanceOf(GoalEditNotAllowedException.class)
                    .hasMessageContaining("No se puede modificar la fecha de cierre a una fecha anterior o igual");

            verify(bankHoldClient, never()).extendHoldsExpiry(any(), any());
        }

        @Test
        @DisplayName("D20: second extension request with a pending extension throws GoalEditNotAllowedException (409)")
        void secondExtensionWithPendingThrows409() {
            openWithContributions.setPendingClosesAt(NOW.plusDays(25));
            openWithContributions.setPendingClosesAtRequestedAt(NOW.minusHours(1));

            GoalUpdateRequestDto dto = GoalUpdateRequestDto.builder()
                    .closesAt(openWithContributions.getClosesAt().plusDays(10))
                    .build();

            assertThatThrownBy(() -> service.update(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, dto))
                    .isInstanceOf(GoalEditNotAllowedException.class)
                    .hasMessageContaining("Ya existe una extensión de fecha de cierre pendiente");

            verify(bankHoldClient, never()).extendHoldsExpiry(any(), any());
        }

        @Test
        @DisplayName("D12: changing benefit_type with contributions is rejected with 409")
        void changingBenefitTypeThrowsGoalEditNotAllowed() {
            GoalUpdateRequestDto dto = GoalUpdateRequestDto.builder()
                    .benefitType(GoalBenefitType.EXTERNAL)
                    .build();

            assertThatThrownBy(() -> service.update(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, dto))
                    .isInstanceOf(GoalEditNotAllowedException.class)
                    .hasMessageContaining("No se puede modificar benefit_type");
        }

        @Test
        @DisplayName("D12: modifying reward_item with contributions is rejected with 409")
        void modifyingRewardItemThrowsGoalEditNotAllowed() {
            GoalUpdateRequestDto dto = GoalUpdateRequestDto.builder()
                    .rewardItem(GoalRewardItemDto.builder().sourceOfferId(99L).build())
                    .build();

            assertThatThrownBy(() -> service.update(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, dto))
                    .isInstanceOf(GoalEditNotAllowedException.class)
                    .hasMessageContaining("No se puede modificar el ítem de recompensa");
        }

        @Test
        @DisplayName("D12: modifying external_benefit with contributions is rejected with 409")
        void modifyingExternalBenefitThrowsGoalEditNotAllowed() {
            GoalUpdateRequestDto dto = GoalUpdateRequestDto.builder()
                    .externalBenefit(GoalExternalBenefitDto.builder().title("Otro").build())
                    .build();

            assertThatThrownBy(() -> service.update(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, dto))
                    .isInstanceOf(GoalEditNotAllowedException.class)
                    .hasMessageContaining("No se puede modificar el beneficio externo");
        }

        @Test
        @DisplayName("D12: modifying contribution_mode with contributions is rejected with 409")
        void modifyingContributionModeThrowsGoalEditNotAllowed() {
            GoalUpdateRequestDto dto = GoalUpdateRequestDto.builder()
                    .contributionMode(GoalContributionMode.FIXED)
                    .build();

            assertThatThrownBy(() -> service.update(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, dto))
                    .isInstanceOf(GoalEditNotAllowedException.class)
                    .hasMessageContaining("No se puede modificar la modalidad de aporte");
        }

        @Test
        @DisplayName("D12: modifying fixed_amount with contributions is rejected with 409")
        void modifyingFixedAmountThrowsGoalEditNotAllowed() {
            openWithContributions.setContributionMode(GoalContributionMode.FIXED);
            openWithContributions.setFixedAmount(new BigDecimal("100.00"));

            GoalUpdateRequestDto dto = GoalUpdateRequestDto.builder()
                    .fixedAmount(new BigDecimal("80.00"))
                    .build();

            assertThatThrownBy(() -> service.update(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, dto))
                    .isInstanceOf(GoalEditNotAllowedException.class)
                    .hasMessageContaining("No se puede modificar el monto fijo");
        }
    }

    @Nested
    @DisplayName("cancel goal tests (US-9475 / Task #9544)")
    class CancelGoalTests {

        @Test
        @DisplayName("cancels open goal successfully")
        void cancelsOpenGoalSuccessfully() {
            GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                    .id(GOAL_ID)
                    .courseId(COURSE_ID)
                    .status(GoalStatus.OPEN)
                    .deleted(false)
                    .build();

            GoalResponseDto expectedDto = GoalResponseDto.builder()
                    .goalId(GOAL_ID)
                    .status(GoalStatus.CANCELLED)
                    .build();

            when(goalRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, GOAL_ID, COURSE_ID))
                    .thenReturn(Optional.of(goal));
            when(goalMapper.toDto(goal)).thenReturn(expectedDto);

            GoalResponseDto result = service.cancel(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID);

            assertThat(result).isNotNull();
            assertThat(result.status()).isEqualTo(GoalStatus.CANCELLED);
            verify(goalClosureService).cancel(goal);
        }

        @Test
        @DisplayName("cancel throws GoalNotOpenException when goal is in DRAFT status")
        void cancelDraftGoalThrowsGoalNotOpenException() {
            GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                    .id(GOAL_ID)
                    .courseId(COURSE_ID)
                    .status(GoalStatus.DRAFT)
                    .deleted(false)
                    .build();

            when(goalRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, GOAL_ID, COURSE_ID))
                    .thenReturn(Optional.of(goal));

            assertThatThrownBy(() -> service.cancel(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID))
                    .isInstanceOf(GoalNotOpenException.class)
                    .hasMessageContaining("DRAFT");
            verify(goalClosureService, never()).cancel(any());
        }

        @Test
        @DisplayName("cancel throws GoalNotOpenException when goal is in SETTLING status")
        void cancelSettlingGoalThrowsGoalNotOpenException() {
            GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                    .id(GOAL_ID)
                    .courseId(COURSE_ID)
                    .status(GoalStatus.SETTLING)
                    .deleted(false)
                    .build();

            when(goalRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, GOAL_ID, COURSE_ID))
                    .thenReturn(Optional.of(goal));

            assertThatThrownBy(() -> service.cancel(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID))
                    .isInstanceOf(GoalNotOpenException.class)
                    .hasMessageContaining("SETTLING");
            verify(goalClosureService, never()).cancel(any());
        }

        @Test
        @DisplayName("cancel throws GoalNotOpenException when goal is in FUNDED status")
        void cancelFundedGoalThrowsGoalNotOpenException() {
            GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                    .id(GOAL_ID)
                    .courseId(COURSE_ID)
                    .status(GoalStatus.FUNDED)
                    .deleted(false)
                    .build();

            when(goalRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, GOAL_ID, COURSE_ID))
                    .thenReturn(Optional.of(goal));

            assertThatThrownBy(() -> service.cancel(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID))
                    .isInstanceOf(GoalNotOpenException.class)
                    .hasMessageContaining("FUNDED");
            verify(goalClosureService, never()).cancel(any());
        }

        @Test
        @DisplayName("cancel throws GoalNotOpenException when goal is in FORFEITING status")
        void cancelForfeitingGoalThrowsGoalNotOpenException() {
            GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                    .id(GOAL_ID)
                    .courseId(COURSE_ID)
                    .status(GoalStatus.FORFEITING)
                    .deleted(false)
                    .build();

            when(goalRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, GOAL_ID, COURSE_ID))
                    .thenReturn(Optional.of(goal));

            assertThatThrownBy(() -> service.cancel(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID))
                    .isInstanceOf(GoalNotOpenException.class)
                    .hasMessageContaining("FORFEITING");
            verify(goalClosureService, never()).cancel(any());
        }

        @Test
        @DisplayName("cancel throws GoalNotOpenException when goal is in FAILED status")
        void cancelFailedGoalThrowsGoalNotOpenException() {
            GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                    .id(GOAL_ID)
                    .courseId(COURSE_ID)
                    .status(GoalStatus.FAILED)
                    .deleted(false)
                    .build();

            when(goalRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, GOAL_ID, COURSE_ID))
                    .thenReturn(Optional.of(goal));

            assertThatThrownBy(() -> service.cancel(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID))
                    .isInstanceOf(GoalNotOpenException.class)
                    .hasMessageContaining("FAILED");
            verify(goalClosureService, never()).cancel(any());
        }

        @Test
        @DisplayName("cancel throws GoalNotOpenException when goal is in CANCELLED status")
        void cancelCancelledGoalThrowsGoalNotOpenException() {
            GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                    .id(GOAL_ID)
                    .courseId(COURSE_ID)
                    .status(GoalStatus.CANCELLED)
                    .deleted(false)
                    .build();

            when(goalRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, GOAL_ID, COURSE_ID))
                    .thenReturn(Optional.of(goal));

            assertThatThrownBy(() -> service.cancel(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID))
                    .isInstanceOf(GoalNotOpenException.class)
                    .hasMessageContaining("CANCELLED");
            verify(goalClosureService, never()).cancel(any());
        }

        @Test
        @DisplayName("cancel throws GoalNotFoundException when goal does not exist")
        void cancelNotFoundGoalThrowsGoalNotFoundException() {
            when(goalRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, GOAL_ID, COURSE_ID))
                    .thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.cancel(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID))
                    .isInstanceOf(GoalNotFoundException.class)
                    .hasMessageContaining(String.valueOf(GOAL_ID));
            verify(goalClosureService, never()).cancel(any());
        }

        @Test
        @DisplayName("cancel throws IllegalArgumentException when courseId is null or blank")
        void cancelWithBlankCourseThrowsIllegalArgumentException() {
            assertThatThrownBy(() -> service.cancel(TestOrganizations.ORG_A, "  ", GOAL_ID))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("cancel throws IllegalArgumentException when goalId is null")
        void cancelWithNullGoalIdThrowsIllegalArgumentException() {
            assertThatThrownBy(() -> service.cancel(TestOrganizations.ORG_A, COURSE_ID, null))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }
}
