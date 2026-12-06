package ar.edu.utn.frc.tup.p4.dtos.goals;

import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy;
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

@DisplayName("GoalUpdateRequestDto: partial update validations and wire serialization")
class GoalUpdateRequestDtoTest {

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

    @Test
    @DisplayName("Empty PATCH request (all nulls) is valid with 0 constraint violations")
    void emptyPatchRequestHasNoViolations() {
        GoalUpdateRequestDto dto = GoalUpdateRequestDto.builder().build();
        Set<ConstraintViolation<GoalUpdateRequestDto>> violations = validator.validate(dto);
        assertThat(violations).isEmpty();
    }

    @Test
    @DisplayName("Partially-populated valid PATCH request has 0 constraint violations")
    void validPartialPatchHasNoViolations() {
        GoalUpdateRequestDto dto = GoalUpdateRequestDto.builder()
                .title("Título actualizado")
                .targetAmount(new BigDecimal("800.00"))
                .closesAt(LocalDateTime.now().plusDays(20))
                .build();

        Set<ConstraintViolation<GoalUpdateRequestDto>> violations = validator.validate(dto);
        assertThat(violations).isEmpty();
    }

    @Test
    @DisplayName("Title constraints: if present, length must be 1..150")
    void titleConstraintsWhenPresent() {
        GoalUpdateRequestDto emptyTitle = GoalUpdateRequestDto.builder().title("").build();
        assertThat(validator.validate(emptyTitle))
                .anyMatch(v -> v.getPropertyPath().toString().equals("title"));

        GoalUpdateRequestDto longTitle = GoalUpdateRequestDto.builder().title("A".repeat(151)).build();
        assertThat(validator.validate(longTitle))
                .anyMatch(v -> v.getPropertyPath().toString().equals("title"));

        GoalUpdateRequestDto maxTitle = GoalUpdateRequestDto.builder().title("A".repeat(150)).build();
        assertThat(validator.validate(maxTitle)).isEmpty();
    }

    @Test
    @DisplayName("Description constraint: maximum 500 characters")
    void descriptionConstraint() {
        GoalUpdateRequestDto longDesc = GoalUpdateRequestDto.builder().description("D".repeat(501)).build();
        assertThat(validator.validate(longDesc))
                .anyMatch(v -> v.getPropertyPath().toString().equals("description"));
    }

    @Test
    @DisplayName("Positive amount constraints on targetAmount, minContribution, maxPerStudent, fixedAmount")
    void positiveAmountConstraints() {
        GoalUpdateRequestDto zeroTarget = GoalUpdateRequestDto.builder().targetAmount(BigDecimal.ZERO).build();
        assertThat(validator.validate(zeroTarget))
                .anyMatch(v -> v.getPropertyPath().toString().equals("targetAmount"));

        GoalUpdateRequestDto negativeTarget = GoalUpdateRequestDto.builder().targetAmount(new BigDecimal("-1")).build();
        assertThat(validator.validate(negativeTarget))
                .anyMatch(v -> v.getPropertyPath().toString().equals("targetAmount"));

        GoalUpdateRequestDto zeroMin = GoalUpdateRequestDto.builder().minContribution(BigDecimal.ZERO).build();
        assertThat(validator.validate(zeroMin))
                .anyMatch(v -> v.getPropertyPath().toString().equals("minContribution"));

        GoalUpdateRequestDto zeroMax = GoalUpdateRequestDto.builder().maxPerStudent(BigDecimal.ZERO).build();
        assertThat(validator.validate(zeroMax))
                .anyMatch(v -> v.getPropertyPath().toString().equals("maxPerStudent"));

        GoalUpdateRequestDto zeroFixed = GoalUpdateRequestDto.builder().fixedAmount(BigDecimal.ZERO).build();
        assertThat(validator.validate(zeroFixed))
                .anyMatch(v -> v.getPropertyPath().toString().equals("fixedAmount"));
    }

    @Test
    @DisplayName("closesAt must be a future timestamp when provided")
    void closesAtFutureConstraint() {
        GoalUpdateRequestDto pastCloses = GoalUpdateRequestDto.builder()
                .closesAt(LocalDateTime.now().minusDays(1))
                .build();
        assertThat(validator.validate(pastCloses))
                .anyMatch(v -> v.getPropertyPath().toString().equals("closesAt"));
    }

    @Test
    @DisplayName("Cascaded @Valid triggers on nested rewardItem and externalBenefit when present")
    void cascadedValidations() {
        GoalUpdateRequestDto invalidReward = GoalUpdateRequestDto.builder()
                .rewardItem(GoalRewardItemDto.builder().sourceOfferId(-1L).build())
                .build();
        assertThat(validator.validate(invalidReward))
                .anyMatch(v -> v.getPropertyPath().toString().equals("rewardItem.sourceOfferId"));

        GoalUpdateRequestDto invalidExternal = GoalUpdateRequestDto.builder()
                .externalBenefit(GoalExternalBenefitDto.builder().title("").build())
                .build();
        assertThat(validator.validate(invalidExternal))
                .anyMatch(v -> v.getPropertyPath().toString().equals("externalBenefit.title"));
    }

    @Test
    @DisplayName("JSON round-trip serializes explicit snake_case names and preserves properties")
    void jsonRoundTrip() throws Exception {
        LocalDateTime closes = LocalDateTime.of(2026, 12, 10, 18, 0, 0);
        GoalUpdateRequestDto dto = GoalUpdateRequestDto.builder()
                .title("Título Parcial")
                .description("Desc")
                .benefitType(GoalBenefitType.EXTERNAL)
                .externalBenefit(GoalExternalBenefitDto.builder().title("Puntos").build())
                .targetAmount(new BigDecimal("750.00"))
                .contributionMode(GoalContributionMode.FREE)
                .minContribution(new BigDecimal("15.00"))
                .maxPerStudent(new BigDecimal("150.00"))
                .fixedAmount(null)
                .closesAt(closes)
                .onFailure(GoalFailurePolicy.REFUND)
                .publish(true)
                .build();

        String json = mapper.writeValueAsString(dto);
        assertThat(json)
                .contains("\"title\":\"Título Parcial\"")
                .contains("\"benefit_type\":\"EXTERNAL\"")
                .contains("\"external_benefit\":")
                .contains("\"target_amount\":750.00")
                .contains("\"contribution_mode\":\"FREE\"")
                .contains("\"min_contribution\":15.00")
                .contains("\"max_per_student\":150.00")
                .contains("\"closes_at\":\"2026-12-10T18:00:00\"")
                .contains("\"on_failure\":\"REFUND\"")
                .contains("\"publish\":true")
                .doesNotContain("benefitType", "externalBenefit", "targetAmount", "contributionMode",
                        "minContribution", "maxPerStudent", "fixedAmount", "closesAt", "onFailure");

        GoalUpdateRequestDto read = mapper.readValue(json, GoalUpdateRequestDto.class);
        assertThat(read.title()).isEqualTo("Título Parcial");
        assertThat(read.benefitType()).isEqualTo(GoalBenefitType.EXTERNAL);
        assertThat(read.targetAmount()).isEqualByComparingTo("750.00");
        assertThat(read.onFailure()).isEqualTo(GoalFailurePolicy.REFUND);
        assertThat(read.publish()).isTrue();
    }
}
