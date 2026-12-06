package ar.edu.utn.frc.tup.p4.dtos.goals;

import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.support.RestWire;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("GoalCreateRequestDto: bean validation, defaults, and wire serialization")
class GoalCreateRequestDtoTest {

    private static ValidatorFactory factory;
    private static Validator validator;
    private final ObjectMapper mapper = RestWire.requestMapper();

    @BeforeAll
    static void setUpValidator() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void closeValidator() {
        factory.close();
    }

    private GoalCreateRequestDto.GoalCreateRequestDtoBuilder baseValidBuilder() {
        return GoalCreateRequestDto.builder()
                .title("Meta comunitaria")
                .description("Descripción válida")
                .benefitType(GoalBenefitType.ITEM)
                .rewardItem(GoalRewardItemDto.builder().sourceOfferId(1L).build())
                .targetAmount(new BigDecimal("1000.00"))
                .contributionMode(GoalContributionMode.FREE)
                .minContribution(new BigDecimal("10.00"))
                .maxPerStudent(new BigDecimal("200.00"))
                .closesAt(LocalDateTime.now().plusDays(30));
    }

    @Test
    @DisplayName("Valid create request with ITEM has 0 constraint violations")
    void validCreateRequestItemHasNoViolations() {
        GoalCreateRequestDto dto = baseValidBuilder().build();
        Set<ConstraintViolation<GoalCreateRequestDto>> violations = validator.validate(dto);
        assertThat(violations).isEmpty();
    }

    @Test
    @DisplayName("Valid create request with EXTERNAL has 0 constraint violations")
    void validCreateRequestExternalHasNoViolations() {
        GoalCreateRequestDto dto = GoalCreateRequestDto.builder()
                .title("Meta con beneficio externo")
                .description("Descripción")
                .benefitType(GoalBenefitType.EXTERNAL)
                .externalBenefit(GoalExternalBenefitDto.builder().title("Puntos extra").build())
                .targetAmount(new BigDecimal("500.00"))
                .contributionMode(GoalContributionMode.FIXED)
                .fixedAmount(new BigDecimal("50.00"))
                .closesAt(LocalDateTime.now().plusDays(15))
                .build();

        Set<ConstraintViolation<GoalCreateRequestDto>> violations = validator.validate(dto);
        assertThat(violations).isEmpty();
    }

    @Test
    @DisplayName("Defaults: onFailure defaults to REFUND and publish defaults to false")
    void defaultsAreAppliedWhenOmitted() {
        GoalCreateRequestDto dto = baseValidBuilder().build();
        assertThat(dto.onFailure()).isEqualTo(GoalFailurePolicy.REFUND);
        assertThat(dto.publish()).isFalse();

        GoalCreateRequestDto explicit = baseValidBuilder()
                .onFailure(GoalFailurePolicy.FORFEIT)
                .publish(true)
                .build();
        assertThat(explicit.onFailure()).isEqualTo(GoalFailurePolicy.FORFEIT);
        assertThat(explicit.publish()).isTrue();
    }

    @Test
    @DisplayName("Title constraints: mandatory, not blank, length 1..150")
    void titleConstraints() {
        GoalCreateRequestDto nullTitle = baseValidBuilder().title(null).build();
        assertThat(validator.validate(nullTitle))
                .anyMatch(v -> v.getPropertyPath().toString().equals("title"));

        GoalCreateRequestDto blankTitle = baseValidBuilder().title("   ").build();
        assertThat(validator.validate(blankTitle))
                .anyMatch(v -> v.getPropertyPath().toString().equals("title"));

        GoalCreateRequestDto longTitle = baseValidBuilder().title("A".repeat(151)).build();
        assertThat(validator.validate(longTitle))
                .anyMatch(v -> v.getPropertyPath().toString().equals("title"));

        GoalCreateRequestDto maxTitle = baseValidBuilder().title("A".repeat(150)).build();
        assertThat(validator.validate(maxTitle)).isEmpty();
    }

    @Test
    @DisplayName("Description constraint: maximum 500 characters")
    void descriptionConstraints() {
        GoalCreateRequestDto longDesc = baseValidBuilder().description("D".repeat(501)).build();
        assertThat(validator.validate(longDesc))
                .anyMatch(v -> v.getPropertyPath().toString().equals("description"));

        GoalCreateRequestDto nullDesc = baseValidBuilder().description(null).build();
        assertThat(validator.validate(nullDesc)).isEmpty();
    }

    @Test
    @DisplayName("Mandatory fields: benefitType, targetAmount, contributionMode, closesAt")
    void mandatoryFields() {
        GoalCreateRequestDto nullBenefit = baseValidBuilder().benefitType(null).build();
        assertThat(validator.validate(nullBenefit))
                .anyMatch(v -> v.getPropertyPath().toString().equals("benefitType"));

        GoalCreateRequestDto nullTarget = baseValidBuilder().targetAmount(null).build();
        assertThat(validator.validate(nullTarget))
                .anyMatch(v -> v.getPropertyPath().toString().equals("targetAmount"));

        GoalCreateRequestDto nullMode = baseValidBuilder().contributionMode(null).build();
        assertThat(validator.validate(nullMode))
                .anyMatch(v -> v.getPropertyPath().toString().equals("contributionMode"));

        GoalCreateRequestDto nullCloses = baseValidBuilder().closesAt(null).build();
        assertThat(validator.validate(nullCloses))
                .anyMatch(v -> v.getPropertyPath().toString().equals("closesAt"));
    }

    @Test
    @DisplayName("Positive amount constraints on targetAmount, minContribution, maxPerStudent, fixedAmount")
    void positiveAmountConstraints() {
        GoalCreateRequestDto zeroTarget = baseValidBuilder().targetAmount(BigDecimal.ZERO).build();
        assertThat(validator.validate(zeroTarget))
                .anyMatch(v -> v.getPropertyPath().toString().equals("targetAmount"));

        GoalCreateRequestDto negativeTarget = baseValidBuilder().targetAmount(new BigDecimal("-10.00")).build();
        assertThat(validator.validate(negativeTarget))
                .anyMatch(v -> v.getPropertyPath().toString().equals("targetAmount"));

        GoalCreateRequestDto zeroMin = baseValidBuilder().minContribution(BigDecimal.ZERO).build();
        assertThat(validator.validate(zeroMin))
                .anyMatch(v -> v.getPropertyPath().toString().equals("minContribution"));

        GoalCreateRequestDto negativeMin = baseValidBuilder().minContribution(new BigDecimal("-1.00")).build();
        assertThat(validator.validate(negativeMin))
                .anyMatch(v -> v.getPropertyPath().toString().equals("minContribution"));

        GoalCreateRequestDto zeroMax = baseValidBuilder().maxPerStudent(BigDecimal.ZERO).build();
        assertThat(validator.validate(zeroMax))
                .anyMatch(v -> v.getPropertyPath().toString().equals("maxPerStudent"));

        GoalCreateRequestDto zeroFixed = baseValidBuilder().fixedAmount(BigDecimal.ZERO).build();
        assertThat(validator.validate(zeroFixed))
                .anyMatch(v -> v.getPropertyPath().toString().equals("fixedAmount"));
    }

    @Test
    @DisplayName("closesAt must be a future timestamp")
    void closesAtFutureConstraint() {
        GoalCreateRequestDto pastCloses = baseValidBuilder()
                .closesAt(LocalDateTime.now().minusDays(1))
                .build();
        assertThat(validator.validate(pastCloses))
                .anyMatch(v -> v.getPropertyPath().toString().equals("closesAt"));
    }

    @Test
    @DisplayName("Cascaded @Valid triggers on nested rewardItem and externalBenefit")
    void cascadedValidations() {
        GoalCreateRequestDto invalidReward = baseValidBuilder()
                .rewardItem(GoalRewardItemDto.builder().sourceOfferId(-1L).build())
                .build();
        assertThat(validator.validate(invalidReward))
                .anyMatch(v -> v.getPropertyPath().toString().equals("rewardItem.sourceOfferId"));

        GoalCreateRequestDto invalidExternal = baseValidBuilder()
                .externalBenefit(GoalExternalBenefitDto.builder().title("").build())
                .build();
        assertThat(validator.validate(invalidExternal))
                .anyMatch(v -> v.getPropertyPath().toString().equals("externalBenefit.title"));
    }

    @Test
    @DisplayName("JSON round-trip serializes explicit snake_case names and preserves properties")
    void jsonRoundTrip() throws Exception {
        LocalDateTime closes = LocalDateTime.of(2026, 11, 30, 23, 59, 59);
        GoalCreateRequestDto dto = GoalCreateRequestDto.builder()
                .title("Meta Proyector")
                .description("Para el aula 101")
                .benefitType(GoalBenefitType.ITEM)
                .rewardItem(GoalRewardItemDto.builder()
                        .sourceOfferId(5L)
                        .templateId("tpl-shield")
                        .itemType(ItemType.SHIELD)
                        .customName("Escudo")
                        .customDescription("Desc")
                        .build())
                .targetAmount(new BigDecimal("1500.00"))
                .contributionMode(GoalContributionMode.FREE)
                .minContribution(new BigDecimal("25.00"))
                .maxPerStudent(new BigDecimal("300.00"))
                .fixedAmount(null)
                .closesAt(closes)
                .onFailure(GoalFailurePolicy.FORFEIT)
                .publish(true)
                .build();

        String json = mapper.writeValueAsString(dto);
        assertThat(json)
                .contains("\"title\":\"Meta Proyector\"")
                .contains("\"description\":\"Para el aula 101\"")
                .contains("\"benefit_type\":\"ITEM\"")
                .contains("\"reward_item\":")
                .contains("\"target_amount\":1500.00")
                .contains("\"contribution_mode\":\"FREE\"")
                .contains("\"min_contribution\":25.00")
                .contains("\"max_per_student\":300.00")
                .contains("\"closes_at\":\"2026-11-30T23:59:59\"")
                .contains("\"on_failure\":\"FORFEIT\"")
                .contains("\"publish\":true")
                .doesNotContain("benefitType", "rewardItem", "targetAmount", "contributionMode",
                        "minContribution", "maxPerStudent", "fixedAmount", "closesAt", "onFailure");

        GoalCreateRequestDto read = mapper.readValue(json, GoalCreateRequestDto.class);
        assertThat(read.title()).isEqualTo("Meta Proyector");
        assertThat(read.benefitType()).isEqualTo(GoalBenefitType.ITEM);
        assertThat(read.targetAmount()).isEqualByComparingTo("1500.00");
        assertThat(read.onFailure()).isEqualTo(GoalFailurePolicy.FORFEIT);
        assertThat(read.publish()).isTrue();
    }

    @Test
    @DisplayName("JSON deserialization applies default onFailure (REFUND) and publish (false) when absent")
    void jsonDeserializationAppliesDefaultsWhenOmitted() throws Exception {
        String json = """
                {
                    "title": "Meta Simple",
                    "benefit_type": "ITEM",
                    "target_amount": 500.00,
                    "contribution_mode": "FIXED",
                    "fixed_amount": 50.00,
                    "closes_at": "2026-12-31T23:59:59"
                }
                """;

        GoalCreateRequestDto dto = mapper.readValue(json, GoalCreateRequestDto.class);
        assertThat(dto.title()).isEqualTo("Meta Simple");
        assertThat(dto.onFailure()).isEqualTo(GoalFailurePolicy.REFUND);
        assertThat(dto.publish()).isFalse();
    }
}
