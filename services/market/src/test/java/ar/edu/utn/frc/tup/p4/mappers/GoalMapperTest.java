package ar.edu.utn.frc.tup.p4.mappers;

import ar.edu.utn.frc.tup.p4.dtos.goals.GoalExternalBenefitDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalRewardItemDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalSummaryDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.OfferConfigurationRequestDto;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ConsumptionRule;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class GoalMapperTest {

    private GoalMapper mapper;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        mapper = new GoalMapper(objectMapper);
    }

    @Test
    @DisplayName("toDto returns null when entity is null")
    void toDtoReturnsNullWhenEntityIsNull() {
        assertThat(mapper.toDto(null)).isNull();
    }

    @Test
    @DisplayName("toDto maps ITEM goal with valid configuration correctly")
    void toDtoMapsItemGoalWithValidConfiguration() throws Exception {
        OfferConfigurationRequestDto configDto = OfferConfigurationRequestDto.builder()
                .multiplier(new BigDecimal("1.50"))
                .boostMode(BoostMode.PER_EXAM)
                .attempts(2)
                .consumptionRule(ConsumptionRule.ALWAYS_CONSUME)
                .build();
        String json = objectMapper.writeValueAsString(configDto);

        LocalDateTime now = LocalDateTime.of(2026, 10, 16, 12, 0);
        LocalDateTime closesAt = now.plusDays(30);

        GoalEntity entity = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(100L)
                .title("Meta Item")
                .description("Descripcion meta item")
                .benefitType(GoalBenefitType.ITEM)
                .sourceOfferId(5L)
                .templateId("tpl-boost")
                .itemType(ItemType.BOOST_XP)
                .itemName("XP Boost")
                .itemDescription("Boost XP para parcial")
                .itemConfiguration(json)
                .iconShape(2)
                .iconVariant("emerald")
                .targetAmount(new BigDecimal("500.00"))
                .committedAmount(new BigDecimal("100.00"))
                .confirmedAmount(new BigDecimal("80.00"))
                .contributorsCount(2)
                .contributionMode(GoalContributionMode.FREE)
                .minContribution(new BigDecimal("20.00"))
                .maxPerStudent(new BigDecimal("150.00"))
                .closesAt(closesAt)
                .publishedAt(now)
                .status(GoalStatus.OPEN)
                .onFailure(GoalFailurePolicy.REFUND)
                .build();

        GoalResponseDto dto = mapper.toDto(entity);

        assertThat(dto).isNotNull();
        assertThat(dto.goalId()).isEqualTo(100L);
        assertThat(dto.title()).isEqualTo("Meta Item");
        assertThat(dto.description()).isEqualTo("Descripcion meta item");
        assertThat(dto.benefitType()).isEqualTo(GoalBenefitType.ITEM);
        assertThat(dto.externalBenefit()).isNull();

        assertThat(dto.rewardItem()).isNotNull();
        assertThat(dto.rewardItem().sourceOfferId()).isEqualTo(5L);
        assertThat(dto.rewardItem().templateId()).isEqualTo("tpl-boost");
        assertThat(dto.rewardItem().itemType()).isEqualTo(ItemType.BOOST_XP);
        assertThat(dto.rewardItem().customName()).isEqualTo("XP Boost");
        assertThat(dto.rewardItem().customDescription()).isEqualTo("Boost XP para parcial");
        assertThat(dto.rewardItem().iconShape()).isEqualTo(2);
        assertThat(dto.rewardItem().iconVariant()).isEqualTo("emerald");
        assertThat(dto.rewardItem().configuration()).isNotNull();
        assertThat(dto.rewardItem().configuration().getMultiplier()).isEqualTo(new BigDecimal("1.50"));
        assertThat(dto.rewardItem().configuration().getBoostMode()).isEqualTo(BoostMode.PER_EXAM);

        assertThat(dto.targetAmount()).isEqualByComparingTo("500.00");
        assertThat(dto.committedAmount()).isEqualByComparingTo("100.00");
        assertThat(dto.confirmedAmount()).isEqualByComparingTo("80.00");
        assertThat(dto.contributorsCount()).isEqualTo(2);
        assertThat(dto.hasContributions()).isTrue();
        assertThat(dto.status()).isEqualTo(GoalStatus.OPEN);
        assertThat(dto.onFailure()).isEqualTo(GoalFailurePolicy.REFUND);
        assertThat(dto.publishedAt()).isEqualTo(now);
        assertThat(dto.closesAt()).isEqualTo(closesAt);
    }

    @Test
    @DisplayName("toDto maps EXTERNAL goal correctly")
    void toDtoMapsExternalGoal() {
        LocalDateTime closesAt = LocalDateTime.of(2026, 11, 20, 18, 0);

        GoalEntity entity = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(200L)
                .title("Meta Externa")
                .description("Descripcion externa")
                .benefitType(GoalBenefitType.EXTERNAL)
                .externalBenefitTitle("Puntos extra")
                .externalBenefitDescription("1 punto para el final")
                .targetAmount(new BigDecimal("300.00"))
                .committedAmount(BigDecimal.ZERO)
                .confirmedAmount(BigDecimal.ZERO)
                .contributorsCount(0)
                .contributionMode(GoalContributionMode.FIXED)
                .fixedAmount(new BigDecimal("50.00"))
                .closesAt(closesAt)
                .publishedAt(null)
                .status(GoalStatus.DRAFT)
                .onFailure(GoalFailurePolicy.FORFEIT)
                .build();

        GoalResponseDto dto = mapper.toDto(entity);

        assertThat(dto).isNotNull();
        assertThat(dto.goalId()).isEqualTo(200L);
        assertThat(dto.benefitType()).isEqualTo(GoalBenefitType.EXTERNAL);
        assertThat(dto.rewardItem()).isNull();
        assertThat(dto.externalBenefit()).isNotNull();
        assertThat(dto.externalBenefit().title()).isEqualTo("Puntos extra");
        assertThat(dto.externalBenefit().description()).isEqualTo("1 punto para el final");
        assertThat(dto.fixedAmount()).isEqualByComparingTo("50.00");
        assertThat(dto.hasContributions()).isFalse();
        assertThat(dto.status()).isEqualTo(GoalStatus.DRAFT);
        assertThat(dto.onFailure()).isEqualTo(GoalFailurePolicy.FORFEIT);
        assertThat(dto.publishedAt()).isNull();
    }

    @Test
    @DisplayName("toDto keeps the external benefit of a FUNDED goal, so the professor can hand it out (US-9474 T05)")
    void toDtoKeepsTheExternalBenefitOfAFundedGoal() {
        GoalEntity entity = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(201L)
                .title("Meta externa cumplida")
                .benefitType(GoalBenefitType.EXTERNAL)
                .externalBenefitTitle("Posponer el parcial")
                .externalBenefitDescription("Se pasa una semana para todo el curso")
                .targetAmount(new BigDecimal("300.00"))
                .committedAmount(new BigDecimal("300.00"))
                .confirmedAmount(new BigDecimal("300.00"))
                .contributorsCount(3)
                .contributionMode(GoalContributionMode.FREE)
                .closesAt(LocalDateTime.of(2026, 11, 20, 18, 0))
                .status(GoalStatus.FUNDED)
                .onFailure(GoalFailurePolicy.REFUND)
                .build();

        GoalResponseDto dto = mapper.toDto(entity);

        assertThat(dto.status()).isEqualTo(GoalStatus.FUNDED);
        assertThat(dto.rewardItem()).isNull();
        assertThat(dto.externalBenefit().title()).isEqualTo("Posponer el parcial");
        assertThat(dto.externalBenefit().description()).isEqualTo("Se pasa una semana para todo el curso");
    }

    @Test
    @DisplayName("toDto handles corrupted JSON gracefully by returning null configuration")
    void toDtoHandlesCorruptedJsonGracefully() {
        GoalEntity entity = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(300L)
                .title("Meta Corrupta")
                .benefitType(GoalBenefitType.ITEM)
                .itemConfiguration("not-valid-json")
                .targetAmount(new BigDecimal("100.00"))
                .status(GoalStatus.DRAFT)
                .build();

        GoalResponseDto dto = mapper.toDto(entity);
        assertThat(dto).isNotNull();
        assertThat(dto.rewardItem()).isNotNull();
        assertThat(dto.rewardItem().configuration()).isNull();
    }

    @Test
    @DisplayName("toDto returns the exact full response for an ITEM goal")
    void toDtoReturnsExactResponseForItemGoal() throws Exception {
        OfferConfigurationRequestDto configDto = OfferConfigurationRequestDto.builder()
                .multiplier(new BigDecimal("1.50"))
                .boostMode(BoostMode.PER_EXAM)
                .attempts(2)
                .consumptionRule(ConsumptionRule.ALWAYS_CONSUME)
                .build();
        LocalDateTime now = LocalDateTime.of(2026, 10, 16, 12, 0);
        GoalEntity entity = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(100L)
                .title("Meta Item")
                .description("Descripcion meta item")
                .benefitType(GoalBenefitType.ITEM)
                .sourceOfferId(5L)
                .templateId("tpl-boost")
                .itemType(ItemType.BOOST_XP)
                .itemName("XP Boost")
                .itemDescription("Boost XP para parcial")
                .itemConfiguration(objectMapper.writeValueAsString(configDto))
                .targetAmount(new BigDecimal("500.00"))
                .committedAmount(new BigDecimal("100.00"))
                .confirmedAmount(new BigDecimal("80.00"))
                .contributorsCount(2)
                .contributionMode(GoalContributionMode.FREE)
                .minContribution(new BigDecimal("20.00"))
                .maxPerStudent(new BigDecimal("150.00"))
                .closesAt(now.plusDays(30))
                .publishedAt(now)
                .status(GoalStatus.OPEN)
                .onFailure(GoalFailurePolicy.REFUND)
                .build();

        GoalResponseDto expected = GoalResponseDto.builder()
                .goalId(100L)
                .title("Meta Item")
                .description("Descripcion meta item")
                .benefitType(GoalBenefitType.ITEM)
                .rewardItem(GoalRewardItemDto.builder()
                        .sourceOfferId(5L)
                        .templateId("tpl-boost")
                        .itemType(ItemType.BOOST_XP)
                        .customName("XP Boost")
                        .customDescription("Boost XP para parcial")
                        .configuration(configDto)
                        .build())
                .externalBenefit(null)
                .targetAmount(new BigDecimal("500.00"))
                .contributionMode(GoalContributionMode.FREE)
                .minContribution(new BigDecimal("20.00"))
                .maxPerStudent(new BigDecimal("150.00"))
                .fixedAmount(null)
                .closesAt(now.plusDays(30))
                .onFailure(GoalFailurePolicy.REFUND)
                .status(GoalStatus.OPEN)
                .committedAmount(new BigDecimal("100.00"))
                .confirmedAmount(new BigDecimal("80.00"))
                .contributorsCount(2)
                .publishedAt(now)
                .hasContributions(true)
                .build();

        assertThat(mapper.toDto(entity)).usingRecursiveComparison().isEqualTo(expected);
    }

    @Test
    @DisplayName("toDto returns the exact full response for an EXTERNAL goal")
    void toDtoReturnsExactResponseForExternalGoal() {
        LocalDateTime closesAt = LocalDateTime.of(2026, 11, 20, 18, 0);
        GoalEntity entity = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(200L)
                .title("Meta Externa")
                .description("Descripcion externa")
                .benefitType(GoalBenefitType.EXTERNAL)
                .externalBenefitTitle("Puntos extra")
                .externalBenefitDescription("1 punto para el final")
                .targetAmount(new BigDecimal("300.00"))
                .committedAmount(BigDecimal.ZERO)
                .confirmedAmount(BigDecimal.ZERO)
                .contributorsCount(0)
                .contributionMode(GoalContributionMode.FIXED)
                .fixedAmount(new BigDecimal("50.00"))
                .closesAt(closesAt)
                .status(GoalStatus.DRAFT)
                .onFailure(GoalFailurePolicy.FORFEIT)
                .build();

        GoalResponseDto expected = GoalResponseDto.builder()
                .goalId(200L)
                .title("Meta Externa")
                .description("Descripcion externa")
                .benefitType(GoalBenefitType.EXTERNAL)
                .rewardItem(null)
                .externalBenefit(GoalExternalBenefitDto.builder()
                        .title("Puntos extra")
                        .description("1 punto para el final")
                        .build())
                .targetAmount(new BigDecimal("300.00"))
                .contributionMode(GoalContributionMode.FIXED)
                .fixedAmount(new BigDecimal("50.00"))
                .closesAt(closesAt)
                .onFailure(GoalFailurePolicy.FORFEIT)
                .status(GoalStatus.DRAFT)
                .committedAmount(BigDecimal.ZERO)
                .confirmedAmount(BigDecimal.ZERO)
                .contributorsCount(0)
                .hasContributions(false)
                .build();

        assertThat(mapper.toDto(entity)).usingRecursiveComparison().isEqualTo(expected);
    }

    @Test
    @DisplayName("toDto returns the exact full response for an ITEM goal with corrupted configuration")
    void toDtoReturnsExactResponseForCorruptedConfiguration() {
        GoalEntity entity = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(300L)
                .title("Meta Corrupta")
                .benefitType(GoalBenefitType.ITEM)
                .itemConfiguration("not-valid-json")
                .targetAmount(new BigDecimal("100.00"))
                .status(GoalStatus.DRAFT)
                .build();

        GoalResponseDto expected = GoalResponseDto.builder()
                .goalId(300L)
                .title("Meta Corrupta")
                .benefitType(GoalBenefitType.ITEM)
                .rewardItem(GoalRewardItemDto.builder().configuration(null).build())
                .targetAmount(new BigDecimal("100.00"))
                .status(GoalStatus.DRAFT)
                .hasContributions(false)
                .build();

        assertThat(mapper.toDto(entity)).usingRecursiveComparison().isEqualTo(expected);
    }

    @Test
    @DisplayName("toRewardItem maps only ITEM goals and parses the stored configuration")
    void toRewardItemMapsOnlyItemGoals() throws Exception {
        OfferConfigurationRequestDto configDto = OfferConfigurationRequestDto.builder()
                .multiplier(new BigDecimal("2.00"))
                .boostMode(BoostMode.PER_EXAM)
                .attempts(1)
                .consumptionRule(ConsumptionRule.ALWAYS_CONSUME)
                .build();
        GoalEntity item = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(1L)
                .benefitType(GoalBenefitType.ITEM)
                .sourceOfferId(7L)
                .templateId("tpl")
                .itemType(ItemType.BOOST_XP)
                .itemName("Nombre")
                .itemDescription("Detalle")
                .itemConfiguration(objectMapper.writeValueAsString(configDto))
                .build();
        GoalEntity external = GoalEntity.builder().organizationId(TestOrganizations.ORG_A).id(2L).benefitType(GoalBenefitType.EXTERNAL).build();

        GoalRewardItemDto reward = mapper.toRewardItem(item);

        assertThat(reward.sourceOfferId()).isEqualTo(7L);
        assertThat(reward.templateId()).isEqualTo("tpl");
        assertThat(reward.itemType()).isEqualTo(ItemType.BOOST_XP);
        assertThat(reward.customName()).isEqualTo("Nombre");
        assertThat(reward.customDescription()).isEqualTo("Detalle");
        assertThat(reward.configuration().getMultiplier()).isEqualTo(new BigDecimal("2.00"));
        assertThat(mapper.toRewardItem(external)).isNull();
    }

    @Test
    @DisplayName("toExternalBenefit maps only EXTERNAL goals")
    void toExternalBenefitMapsOnlyExternalGoals() {
        GoalEntity external = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(2L)
                .benefitType(GoalBenefitType.EXTERNAL)
                .externalBenefitTitle("Titulo")
                .externalBenefitDescription("Detalle")
                .externalBenefitIcon("chest-coins")
                .build();
        GoalEntity item = GoalEntity.builder().organizationId(TestOrganizations.ORG_A).id(1L).benefitType(GoalBenefitType.ITEM).build();

        GoalExternalBenefitDto benefit = mapper.toExternalBenefit(external);

        assertThat(benefit.title()).isEqualTo("Titulo");
        assertThat(benefit.description()).isEqualTo("Detalle");
        assertThat(benefit.icon()).isEqualTo("chest-coins");
        assertThat(mapper.toExternalBenefit(item)).isNull();
    }

    @Test
    @DisplayName("toSummary includes the reward item snapshot of an ITEM goal")
    void toSummaryIncludesRewardItemOfItemGoal() throws Exception {
        OfferConfigurationRequestDto configDto = OfferConfigurationRequestDto.builder()
                .multiplier(new BigDecimal("1.50"))
                .boostMode(BoostMode.PER_EXAM)
                .build();
        GoalEntity item = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(3L)
                .benefitType(GoalBenefitType.ITEM)
                .sourceOfferId(17L)
                .templateId("tpl-shield")
                .itemType(ItemType.BOOST_XP)
                .itemName("Escudo del Estudiante")
                .itemDescription("Protege un intento")
                .itemConfiguration(objectMapper.writeValueAsString(configDto))
                .iconShape(2)
                .iconVariant("emerald")
                .targetAmount(new BigDecimal("1000.00"))
                .confirmedAmount(BigDecimal.ZERO)
                .status(GoalStatus.OPEN)
                .build();

        GoalSummaryDto summary = mapper.toSummary(item, 0, 0L);

        assertThat(summary.externalBenefit()).isNull();
        assertThat(summary.rewardItem().sourceOfferId()).isEqualTo(17L);
        assertThat(summary.rewardItem().templateId()).isEqualTo("tpl-shield");
        assertThat(summary.rewardItem().itemType()).isEqualTo(ItemType.BOOST_XP);
        assertThat(summary.rewardItem().customName()).isEqualTo("Escudo del Estudiante");
        assertThat(summary.rewardItem().customDescription()).isEqualTo("Protege un intento");
        assertThat(summary.rewardItem().iconShape()).isEqualTo(2);
        assertThat(summary.rewardItem().iconVariant()).isEqualTo("emerald");
        assertThat(summary.rewardItem().configuration().getMultiplier()).isEqualTo(new BigDecimal("1.50"));
    }

    @Test
    @DisplayName("toSummary includes the external benefit of an EXTERNAL goal")
    void toSummaryIncludesExternalBenefitOfExternalGoal() {
        GoalEntity external = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(4L)
                .benefitType(GoalBenefitType.EXTERNAL)
                .externalBenefitTitle("Posponer el parcial")
                .externalBenefitDescription("Se pasa una semana para todo el curso")
                .targetAmount(new BigDecimal("300.00"))
                .confirmedAmount(BigDecimal.ZERO)
                .status(GoalStatus.OPEN)
                .build();

        GoalSummaryDto summary = mapper.toSummary(external, 0, 0L);

        assertThat(summary.rewardItem()).isNull();
        assertThat(summary.externalBenefit().title()).isEqualTo("Posponer el parcial");
        assertThat(summary.externalBenefit().description()).isEqualTo("Se pasa una semana para todo el curso");
    }
}
