package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.configs.GoalProperties;
import ar.edu.utn.frc.tup.p4.dtos.common.FieldErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalCreateRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalExternalBenefitDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalRewardItemDto;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.exceptions.GoalDurationExceededException;
import ar.edu.utn.frc.tup.p4.exceptions.GoalInvalidParametersException;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.Period;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for {@link GoalRules} parameterized by rule (§3.1, D23, D31, US-9465).
 */
class GoalRulesTest {

    private static final ZoneId ZONE = ZoneId.of("UTC");
    private static final Instant FIXED_INSTANT = Instant.parse("2026-10-16T12:00:00Z");

    private Clock clock;
    private GoalProperties properties;
    private GoalRules rules;

    @BeforeEach
    void setUp() {
        this.clock = Clock.fixed(FIXED_INSTANT, ZONE);
        this.properties = new GoalProperties();
        this.properties.setMaxDuration(Period.ofMonths(2));
        this.rules = new GoalRules(properties, clock);
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    private GoalRewardItemDto sampleRewardItem() {
        return GoalRewardItemDto.builder()
                .itemType(ItemType.SHIELD)
                .customName("Shield of Valor")
                .customDescription("Protects in exams")
                .build();
    }

    private GoalExternalBenefitDto sampleExternalBenefit() {
        return GoalExternalBenefitDto.builder()
                .title("Bonus Point")
                .description("One bonus point on midterm")
                .build();
    }

    @Nested
    @DisplayName("FREE modality parameter rules (§3.1)")
    class FreeContributionModeTests {

        @Test
        @DisplayName("FREE mode with no min and no max is valid")
        void freeMode_noMinNoMax_valid() {
            List<FieldErrorApi> errors = new ArrayList<>();
            rules.validateContributionParameters(
                    GoalContributionMode.FREE,
                    BigDecimal.valueOf(1000),
                    null,
                    null,
                    null,
                    errors
            );
            assertThat(errors).isEmpty();
        }

        @ParameterizedTest
        @CsvSource({
                "1, 1000",
                "50, 1000",
                "1000, 1000"
        })
        @DisplayName("FREE mode with min_contribution between 1 and target_amount is valid")
        void freeMode_validMinContribution(String minStr, String targetStr) {
            List<FieldErrorApi> errors = new ArrayList<>();
            rules.validateContributionParameters(
                    GoalContributionMode.FREE,
                    new BigDecimal(targetStr),
                    new BigDecimal(minStr),
                    null,
                    null,
                    errors
            );
            assertThat(errors).isEmpty();
        }

        @ParameterizedTest
        @CsvSource({
                "50, 50",
                "50, 200",
                "1, 1000"
        })
        @DisplayName("FREE mode with max_per_student >= min_contribution is valid")
        void freeMode_validMaxPerStudent(String minStr, String maxStr) {
            List<FieldErrorApi> errors = new ArrayList<>();
            rules.validateContributionParameters(
                    GoalContributionMode.FREE,
                    BigDecimal.valueOf(1000),
                    new BigDecimal(minStr),
                    new BigDecimal(maxStr),
                    null,
                    errors
            );
            assertThat(errors).isEmpty();
        }

        @Test
        @DisplayName("FREE mode with max_per_student >= 1 when min_contribution is null is valid")
        void freeMode_validMaxWhenMinNull() {
            List<FieldErrorApi> errors = new ArrayList<>();
            rules.validateContributionParameters(
                    GoalContributionMode.FREE,
                    BigDecimal.valueOf(1000),
                    null,
                    BigDecimal.valueOf(250),
                    null,
                    errors
            );
            assertThat(errors).isEmpty();
        }

        @ParameterizedTest
        @ValueSource(strings = {"0", "-1", "0.99"})
        @DisplayName("FREE mode rejects min_contribution < 1")
        void freeMode_rejectsMinContributionLessThanOne(String minStr) {
            List<FieldErrorApi> errors = new ArrayList<>();
            rules.validateContributionParameters(
                    GoalContributionMode.FREE,
                    BigDecimal.valueOf(1000),
                    new BigDecimal(minStr),
                    null,
                    null,
                    errors
            );
            assertThat(errors).hasSize(1);
            assertThat(errors.getFirst().getField()).isEqualTo(GoalRules.FIELD_MIN_CONTRIBUTION);
            assertThat(errors.getFirst().getMessage()).contains("mayor o igual a 1");
        }

        @ParameterizedTest
        @ValueSource(strings = {"1001", "2000"})
        @DisplayName("FREE mode rejects min_contribution > target_amount")
        void freeMode_rejectsMinContributionGreaterThanTarget(String minStr) {
            List<FieldErrorApi> errors = new ArrayList<>();
            rules.validateContributionParameters(
                    GoalContributionMode.FREE,
                    BigDecimal.valueOf(1000),
                    new BigDecimal(minStr),
                    null,
                    null,
                    errors
            );
            assertThat(errors).hasSize(1);
            assertThat(errors.getFirst().getField()).isEqualTo(GoalRules.FIELD_MIN_CONTRIBUTION);
            assertThat(errors.getFirst().getMessage()).contains("no puede superar el monto objetivo");
        }

        @Test
        @DisplayName("FREE mode rejects max_per_student < min_contribution")
        void freeMode_rejectsMaxLessThanMin() {
            List<FieldErrorApi> errors = new ArrayList<>();
            rules.validateContributionParameters(
                    GoalContributionMode.FREE,
                    BigDecimal.valueOf(1000),
                    BigDecimal.valueOf(50),
                    BigDecimal.valueOf(40),
                    null,
                    errors
            );
            assertThat(errors).hasSize(1);
            assertThat(errors.getFirst().getField()).isEqualTo(GoalRules.FIELD_MAX_PER_STUDENT);
            assertThat(errors.getFirst().getMessage()).contains("mayor o igual al aporte mínimo");
        }

        @ParameterizedTest
        @ValueSource(strings = {"0", "-10", "0.50"})
        @DisplayName("FREE mode rejects max_per_student < 1 when min_contribution is null")
        void freeMode_rejectsMaxLessThanOneWhenMinNull(String maxStr) {
            List<FieldErrorApi> errors = new ArrayList<>();
            rules.validateContributionParameters(
                    GoalContributionMode.FREE,
                    BigDecimal.valueOf(1000),
                    null,
                    new BigDecimal(maxStr),
                    null,
                    errors
            );
            assertThat(errors).hasSize(1);
            assertThat(errors.getFirst().getField()).isEqualTo(GoalRules.FIELD_MAX_PER_STUDENT);
            assertThat(errors.getFirst().getMessage()).contains("mayor o igual a 1");
        }

        @Test
        @DisplayName("FREE mode rejects fixed_amount present")
        void freeMode_rejectsFixedAmountPresent() {
            List<FieldErrorApi> errors = new ArrayList<>();
            rules.validateContributionParameters(
                    GoalContributionMode.FREE,
                    BigDecimal.valueOf(1000),
                    null,
                    null,
                    BigDecimal.valueOf(100),
                    errors
            );
            assertThat(errors).hasSize(1);
            assertThat(errors.getFirst().getField()).isEqualTo(GoalRules.FIELD_FIXED_AMOUNT);
            assertThat(errors.getFirst().getMessage()).contains("está prohibido en modalidad FREE");
        }
    }

    @Nested
    @DisplayName("FIXED modality parameter rules (§3.1)")
    class FixedContributionModeTests {

        @ParameterizedTest
        @CsvSource({
                "1, 1000",
                "100, 1000",
                "1000, 1000"
        })
        @DisplayName("FIXED mode with valid fixed_amount and no min/max is valid")
        void fixedMode_validFixedAmount(String fixedStr, String targetStr) {
            List<FieldErrorApi> errors = new ArrayList<>();
            rules.validateContributionParameters(
                    GoalContributionMode.FIXED,
                    new BigDecimal(targetStr),
                    null,
                    null,
                    new BigDecimal(fixedStr),
                    errors
            );
            assertThat(errors).isEmpty();
        }

        @Test
        @DisplayName("FIXED mode rejects missing fixed_amount")
        void fixedMode_rejectsMissingFixedAmount() {
            List<FieldErrorApi> errors = new ArrayList<>();
            rules.validateContributionParameters(
                    GoalContributionMode.FIXED,
                    BigDecimal.valueOf(1000),
                    null,
                    null,
                    null,
                    errors
            );
            assertThat(errors).hasSize(1);
            assertThat(errors.getFirst().getField()).isEqualTo(GoalRules.FIELD_FIXED_AMOUNT);
            assertThat(errors.getFirst().getMessage()).contains("es obligatorio en modalidad FIXED");
        }

        @ParameterizedTest
        @ValueSource(strings = {"0", "-5", "0.99"})
        @DisplayName("FIXED mode rejects fixed_amount < 1")
        void fixedMode_rejectsFixedAmountLessThanOne(String fixedStr) {
            List<FieldErrorApi> errors = new ArrayList<>();
            rules.validateContributionParameters(
                    GoalContributionMode.FIXED,
                    BigDecimal.valueOf(1000),
                    null,
                    null,
                    new BigDecimal(fixedStr),
                    errors
            );
            assertThat(errors).hasSize(1);
            assertThat(errors.getFirst().getField()).isEqualTo(GoalRules.FIELD_FIXED_AMOUNT);
            assertThat(errors.getFirst().getMessage()).contains("mayor o igual a 1");
        }

        @ParameterizedTest
        @ValueSource(strings = {"1001", "1500"})
        @DisplayName("FIXED mode rejects fixed_amount > target_amount")
        void fixedMode_rejectsFixedAmountGreaterThanTarget(String fixedStr) {
            List<FieldErrorApi> errors = new ArrayList<>();
            rules.validateContributionParameters(
                    GoalContributionMode.FIXED,
                    BigDecimal.valueOf(1000),
                    null,
                    null,
                    new BigDecimal(fixedStr),
                    errors
            );
            assertThat(errors).hasSize(1);
            assertThat(errors.getFirst().getField()).isEqualTo(GoalRules.FIELD_FIXED_AMOUNT);
            assertThat(errors.getFirst().getMessage()).contains("no puede superar el monto objetivo");
        }

        @Test
        @DisplayName("FIXED mode rejects min_contribution and max_per_student")
        void fixedMode_rejectsMinAndMax() {
            List<FieldErrorApi> errors = new ArrayList<>();
            rules.validateContributionParameters(
                    GoalContributionMode.FIXED,
                    BigDecimal.valueOf(1000),
                    BigDecimal.valueOf(50),
                    BigDecimal.valueOf(200),
                    BigDecimal.valueOf(100),
                    errors
            );
            assertThat(errors).hasSize(2);
            assertThat(errors).extracting(FieldErrorApi::getField)
                    .containsExactlyInAnyOrder(GoalRules.FIELD_MIN_CONTRIBUTION, GoalRules.FIELD_MAX_PER_STUDENT);
        }
    }

    @Nested
    @DisplayName("Benefit type exclusivity rules (D31)")
    class BenefitTypeTests {

        @Test
        @DisplayName("benefit_type = ITEM requires reward_item and forbids external_benefit")
        void itemBenefit_valid() {
            List<FieldErrorApi> errors = new ArrayList<>();
            rules.validateBenefit(
                    GoalBenefitType.ITEM,
                    sampleRewardItem(),
                    null,
                    errors
            );
            assertThat(errors).isEmpty();
        }

        @Test
        @DisplayName("benefit_type = ITEM rejects missing reward_item")
        void itemBenefit_rejectsMissingRewardItem() {
            List<FieldErrorApi> errors = new ArrayList<>();
            rules.validateBenefit(
                    GoalBenefitType.ITEM,
                    null,
                    null,
                    errors
            );
            assertThat(errors).hasSize(1);
            assertThat(errors.getFirst().getField()).isEqualTo(GoalRules.FIELD_REWARD_ITEM);
            assertThat(errors.getFirst().getMessage()).contains("es obligatorio cuando benefit_type es ITEM");
        }

        @Test
        @DisplayName("benefit_type = ITEM rejects present external_benefit")
        void itemBenefit_rejectsPresentExternalBenefit() {
            List<FieldErrorApi> errors = new ArrayList<>();
            rules.validateBenefit(
                    GoalBenefitType.ITEM,
                    sampleRewardItem(),
                    sampleExternalBenefit(),
                    errors
            );
            assertThat(errors).hasSize(1);
            assertThat(errors.getFirst().getField()).isEqualTo(GoalRules.FIELD_EXTERNAL_BENEFIT);
            assertThat(errors.getFirst().getMessage()).contains("está prohibido cuando benefit_type es ITEM");
        }

        @Test
        @DisplayName("benefit_type = EXTERNAL requires external_benefit and forbids reward_item")
        void externalBenefit_valid() {
            List<FieldErrorApi> errors = new ArrayList<>();
            rules.validateBenefit(
                    GoalBenefitType.EXTERNAL,
                    null,
                    sampleExternalBenefit(),
                    errors
            );
            assertThat(errors).isEmpty();
        }

        @Test
        @DisplayName("benefit_type = EXTERNAL rejects missing external_benefit")
        void externalBenefit_rejectsMissingExternalBenefit() {
            List<FieldErrorApi> errors = new ArrayList<>();
            rules.validateBenefit(
                    GoalBenefitType.EXTERNAL,
                    null,
                    null,
                    errors
            );
            assertThat(errors).hasSize(1);
            assertThat(errors.getFirst().getField()).isEqualTo(GoalRules.FIELD_EXTERNAL_BENEFIT);
            assertThat(errors.getFirst().getMessage()).contains("es obligatorio cuando benefit_type es EXTERNAL");
        }

        @Test
        @DisplayName("benefit_type = EXTERNAL rejects present reward_item")
        void externalBenefit_rejectsPresentRewardItem() {
            List<FieldErrorApi> errors = new ArrayList<>();
            rules.validateBenefit(
                    GoalBenefitType.EXTERNAL,
                    sampleRewardItem(),
                    sampleExternalBenefit(),
                    errors
            );
            assertThat(errors).hasSize(1);
            assertThat(errors.getFirst().getField()).isEqualTo(GoalRules.FIELD_REWARD_ITEM);
            assertThat(errors.getFirst().getMessage()).contains("está prohibido cuando benefit_type es EXTERNAL");
        }

        @Test
        @DisplayName("benefit_type null is rejected")
        void benefitType_null_rejected() {
            List<FieldErrorApi> errors = new ArrayList<>();
            rules.validateBenefit(
                    null,
                    null,
                    null,
                    errors
            );
            assertThat(errors).hasSize(1);
            assertThat(errors.getFirst().getField()).isEqualTo(GoalRules.FIELD_BENEFIT_TYPE);
        }
    }

    @Nested
    @DisplayName("General parameter and target amount rules")
    class GeneralParameterTests {

        @Test
        @DisplayName("target_amount null is rejected")
        void targetAmount_null_rejected() {
            List<FieldErrorApi> errors = new ArrayList<>();
            rules.validateContributionParameters(
                    GoalContributionMode.FREE,
                    null,
                    null,
                    null,
                    null,
                    errors
            );
            assertThat(errors).hasSize(1);
            assertThat(errors.getFirst().getField()).isEqualTo(GoalRules.FIELD_TARGET_AMOUNT);
        }

        @ParameterizedTest
        @ValueSource(strings = {"0", "-100", "-0.01"})
        @DisplayName("target_amount <= 0 is rejected")
        void targetAmount_nonPositive_rejected(String amountStr) {
            List<FieldErrorApi> errors = new ArrayList<>();
            rules.validateContributionParameters(
                    GoalContributionMode.FREE,
                    new BigDecimal(amountStr),
                    null,
                    null,
                    null,
                    errors
            );
            assertThat(errors).hasSize(1);
            assertThat(errors.getFirst().getField()).isEqualTo(GoalRules.FIELD_TARGET_AMOUNT);
            assertThat(errors.getFirst().getMessage()).contains("debe ser mayor a 0");
        }

        @Test
        @DisplayName("contribution_mode null is rejected")
        void contributionMode_null_rejected() {
            List<FieldErrorApi> errors = new ArrayList<>();
            rules.validateContributionParameters(
                    null,
                    BigDecimal.valueOf(1000),
                    null,
                    null,
                    null,
                    errors
            );
            assertThat(errors).hasSize(1);
            assertThat(errors.getFirst().getField()).isEqualTo(GoalRules.FIELD_CONTRIBUTION_MODE);
        }

        @Test
        @DisplayName("validateContributionParameters convenience overload throws on violation")
        void convenienceOverload_throwsOnViolation() {
            assertThatThrownBy(() -> rules.validateContributionParameters(
                    GoalContributionMode.FIXED,
                    BigDecimal.valueOf(1000),
                    null,
                    null,
                    null
            )).isInstanceOf(GoalInvalidParametersException.class)
                    .satisfies(ex -> {
                        GoalInvalidParametersException e = (GoalInvalidParametersException) ex;
                        assertThat(e.getErrors()).hasSize(1);
                        assertThat(e.getErrors().getFirst().getField()).isEqualTo(GoalRules.FIELD_FIXED_AMOUNT);
                    });
        }

        @Test
        @DisplayName("validateBenefit convenience overload throws on violation")
        void convenienceBenefitOverload_throwsOnViolation() {
            assertThatThrownBy(() -> rules.validateBenefit(
                    GoalBenefitType.ITEM,
                    null,
                    null
            )).isInstanceOf(GoalInvalidParametersException.class)
                    .satisfies(ex -> {
                        GoalInvalidParametersException e = (GoalInvalidParametersException) ex;
                        assertThat(e.getErrors()).hasSize(1);
                        assertThat(e.getErrors().getFirst().getField()).isEqualTo(GoalRules.FIELD_REWARD_ITEM);
                    });
        }
    }

    @Nested
    @DisplayName("closes_at and max duration rules (§3.1, D23)")
    class ClosesAtDurationTests {

        @Test
        @DisplayName("closes_at within 2 months from now is valid")
        void closesAt_withinMaxDuration_valid() {
            LocalDateTime closesAt = now().plusMonths(1);
            assertThatCode(() -> rules.validateClosesAt(closesAt))
                    .doesNotThrowAnyException();
        }

        @Test
        @DisplayName("closes_at exactly at 2 months boundary is valid")
        void closesAt_exactlyAtBoundary_valid() {
            LocalDateTime closesAt = now().plusMonths(2);
            assertThatCode(() -> rules.validateClosesAt(closesAt))
                    .doesNotThrowAnyException();
        }

        @Test
        @DisplayName("closes_at in the past relative to now throws GoalInvalidParametersException")
        void closesAt_inPast_throwsInvalidParameters() {
            LocalDateTime closesAt = now().minusSeconds(1);
            assertThatThrownBy(() -> rules.validateClosesAt(closesAt))
                    .isInstanceOf(GoalInvalidParametersException.class)
                    .hasMessageContaining("posterior a la fecha actual")
                    .satisfies(ex -> {
                        GoalInvalidParametersException e = (GoalInvalidParametersException) ex;
                        assertThat(e.getErrors()).hasSize(1);
                        assertThat(e.getErrors().getFirst().getField()).isEqualTo(GoalRules.FIELD_CLOSES_AT);
                    });
        }

        @Test
        @DisplayName("closes_at equal to now throws GoalInvalidParametersException")
        void closesAt_equalToNow_throwsInvalidParameters() {
            LocalDateTime closesAt = now();
            assertThatThrownBy(() -> rules.validateClosesAt(closesAt))
                    .isInstanceOf(GoalInvalidParametersException.class)
                    .hasMessageContaining("posterior a la fecha actual");
        }

        @Test
        @DisplayName("closes_at null throws GoalInvalidParametersException")
        void closesAt_null_throwsInvalidParameters() {
            assertThatThrownBy(() -> rules.validateClosesAt(null))
                    .isInstanceOf(GoalInvalidParametersException.class)
                    .hasMessageContaining("obligatoria");
        }

        @Test
        @DisplayName("closes_at exceeding 2 months throws GoalDurationExceededException")
        void closesAt_exceedingMaxDuration_throwsDurationExceeded() {
            LocalDateTime closesAt = now().plusMonths(2).plusSeconds(1);
            assertThatThrownBy(() -> rules.validateClosesAt(closesAt))
                    .isInstanceOf(GoalDurationExceededException.class)
                    .hasMessageContaining("duración máxima permitida")
                    .satisfies(ex -> {
                        GoalDurationExceededException e = (GoalDurationExceededException) ex;
                        assertThat(e.getField()).isEqualTo(GoalRules.FIELD_CLOSES_AT);
                    });
        }

        @Test
        @DisplayName("closes_at plus margin exceeding holdMaxTtl throws GoalDurationExceededException")
        void closesAt_exceedingHoldMaxTtl_throwsDurationExceeded() {
            properties.setHoldMaxTtl(Duration.ofDays(10));
            // closes in 10 days: 10 days + 1 hour margin = 10 days 1 hour > 10 days
            LocalDateTime closesAt = now().plusDays(10);
            assertThatThrownBy(() -> rules.validateClosesAt(closesAt))
                    .isInstanceOf(GoalDurationExceededException.class)
                    .hasMessageContaining("tiempo máximo de reserva permitido")
                    .satisfies(ex -> {
                        GoalDurationExceededException e = (GoalDurationExceededException) ex;
                        assertThat(e.getField()).isEqualTo(GoalRules.FIELD_CLOSES_AT);
                    });

            // closes in 9 days: 9 days + 1 hour margin <= 10 days -> succeeds
            assertThatCode(() -> rules.validateClosesAt(now().plusDays(9)))
                    .doesNotThrowAnyException();
        }

        @Test
        @DisplayName("closes_at evaluated against published_at uses published_at as reference")
        void closesAt_againstPublishedAt_usesPublishedAtReference() {
            LocalDateTime publishedAt = now().minusDays(10);
            // 2 months from publishedAt is (now - 10 days + 2 months)
            LocalDateTime validClosesAt = publishedAt.plusMonths(2);
            LocalDateTime invalidClosesAt = publishedAt.plusMonths(2).plusSeconds(1);

            assertThatCode(() -> rules.validateClosesAt(validClosesAt, publishedAt))
                    .doesNotThrowAnyException();

            assertThatThrownBy(() -> rules.validateClosesAt(invalidClosesAt, publishedAt))
                    .isInstanceOf(GoalDurationExceededException.class);
        }
    }

    @Nested
    @DisplayName("Publication revalidation of draft goals")
    class PublicationRevalidationTests {

        @Test
        @DisplayName("validatePublication with valid entity and future closes_at succeeds")
        void validatePublication_validGoal_succeeds() {
            LocalDateTime publishedAt = now();
            GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                    .closesAt(now().plusMonths(1))
                    .build();

            assertThatCode(() -> rules.validatePublication(goal, publishedAt))
                    .doesNotThrowAnyException();
        }

        @Test
        @DisplayName("validatePublication using default now clock succeeds")
        void validatePublication_defaultNow_succeeds() {
            GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                    .closesAt(now().plusDays(20))
                    .build();

            assertThatCode(() -> rules.validatePublication(goal))
                    .doesNotThrowAnyException();
        }

        @Test
        @DisplayName("validatePublication fails if closes_at expired before publication")
        void validatePublication_expiredClosesAt_fails() {
            LocalDateTime publishedAt = now();
            GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                    .closesAt(now().minusDays(1))
                    .build();

            assertThatThrownBy(() -> rules.validatePublication(goal, publishedAt))
                    .isInstanceOf(GoalInvalidParametersException.class)
                    .hasMessageContaining("posterior a la fecha actual");
        }

        @Test
        @DisplayName("validatePublication fails if closes_at exceeds max duration from publication")
        void validatePublication_exceedsDurationFromPublication_fails() {
            LocalDateTime publishedAt = now();
            GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                    .closesAt(publishedAt.plusMonths(2).plusDays(1))
                    .build();

            assertThatThrownBy(() -> rules.validatePublication(goal, publishedAt))
                    .isInstanceOf(GoalDurationExceededException.class);
        }

        @Test
        @DisplayName("validatePublication throws on null goal entity")
        void validatePublication_nullGoal_throwsIllegalArgument() {
            assertThatThrownBy(() -> rules.validatePublication((GoalEntity) null, now()))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Nested
    @DisplayName("validateCreate full request validation")
    class ValidateCreateTests {

        @Test
        @DisplayName("Valid FREE goal create request succeeds")
        void validateCreate_validFreeRequest_succeeds() {
            GoalCreateRequestDto request = GoalCreateRequestDto.builder()
                    .title("Laboratorio de Computación")
                    .description("Nuevos teclados")
                    .benefitType(GoalBenefitType.ITEM)
                    .rewardItem(sampleRewardItem())
                    .targetAmount(BigDecimal.valueOf(1000))
                    .contributionMode(GoalContributionMode.FREE)
                    .minContribution(BigDecimal.valueOf(50))
                    .maxPerStudent(BigDecimal.valueOf(200))
                    .closesAt(now().plusMonths(1))
                    .publish(false)
                    .onFailure(GoalFailurePolicy.REFUND)
                    .build();

            assertThatCode(() -> rules.validateCreate(request))
                    .doesNotThrowAnyException();
        }

        @Test
        @DisplayName("Valid FIXED goal create request with publish=true succeeds")
        void validateCreate_validFixedRequestPublished_succeeds() {
            GoalCreateRequestDto request = GoalCreateRequestDto.builder()
                    .title("Punto extra en examen")
                    .benefitType(GoalBenefitType.EXTERNAL)
                    .externalBenefit(sampleExternalBenefit())
                    .targetAmount(BigDecimal.valueOf(500))
                    .contributionMode(GoalContributionMode.FIXED)
                    .fixedAmount(BigDecimal.valueOf(50))
                    .closesAt(now().plusMonths(2))
                    .publish(true)
                    .build();

            assertThatCode(() -> rules.validateCreate(request))
                    .doesNotThrowAnyException();
        }

        @Test
        @DisplayName("validateCreate throws IllegalArgumentException on null request")
        void validateCreate_nullRequest_throwsIllegalArgument() {
            assertThatThrownBy(() -> rules.validateCreate(null))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("validateCreate collects multiple field errors in single exception")
        void validateCreate_multipleErrors_collectedTogether() {
            GoalCreateRequestDto request = GoalCreateRequestDto.builder()
                    .title("Meta inválida")
                    .benefitType(GoalBenefitType.ITEM)
                    .rewardItem(null) // error: reward_item missing
                    .externalBenefit(sampleExternalBenefit()) // error: external_benefit forbidden
                    .targetAmount(BigDecimal.valueOf(1000))
                    .contributionMode(GoalContributionMode.FIXED)
                    .minContribution(BigDecimal.valueOf(50)) // error: min_contribution forbidden in FIXED
                    .maxPerStudent(BigDecimal.valueOf(200)) // error: max_per_student forbidden in FIXED
                    .fixedAmount(null) // error: fixed_amount required in FIXED
                    .closesAt(now().minusDays(1)) // error: closes_at in the past
                    .build();

            assertThatThrownBy(() -> rules.validateCreate(request))
                    .isInstanceOf(GoalInvalidParametersException.class)
                    .satisfies(ex -> {
                        GoalInvalidParametersException e = (GoalInvalidParametersException) ex;
                        List<String> fields = e.getErrors().stream().map(FieldErrorApi::getField).toList();
                        assertThat(fields).containsExactlyInAnyOrder(
                                GoalRules.FIELD_REWARD_ITEM,
                                GoalRules.FIELD_EXTERNAL_BENEFIT,
                                GoalRules.FIELD_FIXED_AMOUNT,
                                GoalRules.FIELD_MIN_CONTRIBUTION,
                                GoalRules.FIELD_MAX_PER_STUDENT,
                                GoalRules.FIELD_CLOSES_AT
                        );
                    });
        }

        @Test
        @DisplayName("validateCreate throws GoalDurationExceededException when only duration is exceeded")
        void validateCreate_durationExceeded_throwsDurationExceeded() {
            GoalCreateRequestDto request = GoalCreateRequestDto.builder()
                    .title("Duración excedida")
                    .benefitType(GoalBenefitType.EXTERNAL)
                    .externalBenefit(sampleExternalBenefit())
                    .targetAmount(BigDecimal.valueOf(1000))
                    .contributionMode(GoalContributionMode.FREE)
                    .closesAt(now().plusMonths(3))
                    .build();

            assertThatThrownBy(() -> rules.validateCreate(request))
                    .isInstanceOf(GoalDurationExceededException.class);
        }
    }

    @Nested
    @DisplayName("GoalProperties configuration binding")
    class GoalPropertiesTests {

        @Test
        @DisplayName("GoalProperties defaults to P2M")
        void goalProperties_defaultIsTwoMonths() {
            GoalProperties props = new GoalProperties();
            assertThat(props.getMaxDuration()).isEqualTo(Period.ofMonths(2));
            assertThat(GoalProperties.DEFAULT_MAX_DURATION).isEqualTo(Period.ofMonths(2));
        }

        @Test
        @DisplayName("GoalProperties accepts custom period")
        void goalProperties_customPeriod() {
            GoalProperties props = new GoalProperties();
            props.setMaxDuration(Period.ofDays(45));
            assertThat(props.getMaxDuration()).isEqualTo(Period.ofDays(45));
        }
    }

    @Nested
    @DisplayName("Whole coin domain validation rules")
    class WholeCoinValidationTests {

        @ParameterizedTest
        @ValueSource(strings = {"500.75", "100.5", "0.01", "1000.0001"})
        @DisplayName("validateCreate rejects fractional target_amount")
        void validateCreate_fractionalTargetAmount_rejected(String amountStr) {
            GoalCreateRequestDto request = GoalCreateRequestDto.builder()
                    .title("Meta fraccionaria")
                    .benefitType(GoalBenefitType.EXTERNAL)
                    .externalBenefit(sampleExternalBenefit())
                    .targetAmount(new BigDecimal(amountStr))
                    .contributionMode(GoalContributionMode.FREE)
                    .closesAt(now().plusDays(10))
                    .build();

            assertThatThrownBy(() -> rules.validateCreate(request))
                    .isInstanceOf(GoalInvalidParametersException.class)
                    .satisfies(ex -> {
                        GoalInvalidParametersException e = (GoalInvalidParametersException) ex;
                        assertThat(e.getErrors()).anyMatch(err ->
                                GoalRules.FIELD_TARGET_AMOUNT.equals(err.getField())
                                        && err.getMessage().contains("número entero de monedas"));
                    });
        }

        @Test
        @DisplayName("validateCreate accepts whole coin target_amount with trailing zeroes")
        void validateCreate_wholeCoinWithTrailingZeroes_accepted() {
            GoalCreateRequestDto request = GoalCreateRequestDto.builder()
                    .title("Meta entera")
                    .benefitType(GoalBenefitType.EXTERNAL)
                    .externalBenefit(sampleExternalBenefit())
                    .targetAmount(new BigDecimal("500.00"))
                    .contributionMode(GoalContributionMode.FREE)
                    .closesAt(now().plusDays(10))
                    .build();

            assertThatCode(() -> rules.validateCreate(request)).doesNotThrowAnyException();
        }

        @Test
        @DisplayName("validateContributionParameters rejects fractional min_contribution and max_per_student in FREE mode")
        void validateContributionParameters_fractionalMinAndMax_rejected() {
            List<FieldErrorApi> errors = new ArrayList<>();
            rules.validateContributionParameters(
                    GoalContributionMode.FREE,
                    new BigDecimal("1000"),
                    new BigDecimal("10.50"),
                    new BigDecimal("100.25"),
                    null,
                    errors
            );

            assertThat(errors).anyMatch(err -> GoalRules.FIELD_MIN_CONTRIBUTION.equals(err.getField())
                    && err.getMessage().contains("número entero de monedas"));
            assertThat(errors).anyMatch(err -> GoalRules.FIELD_MAX_PER_STUDENT.equals(err.getField())
                    && err.getMessage().contains("número entero de monedas"));
        }

        @Test
        @DisplayName("validateContributionParameters rejects fractional fixed_amount in FIXED mode")
        void validateContributionParameters_fractionalFixedAmount_rejected() {
            List<FieldErrorApi> errors = new ArrayList<>();
            rules.validateContributionParameters(
                    GoalContributionMode.FIXED,
                    new BigDecimal("1000"),
                    null,
                    null,
                    new BigDecimal("50.75"),
                    errors
            );

            assertThat(errors).anyMatch(err -> GoalRules.FIELD_FIXED_AMOUNT.equals(err.getField())
                    && err.getMessage().contains("número entero de monedas"));
        }

        @Test
        @DisplayName("validatePublication rejects goal entity with fractional target_amount as domain defense")
        void validatePublication_fractionalTargetAmount_rejected() {
            GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                    .targetAmount(new BigDecimal("500.75"))
                    .closesAt(now().plusDays(10))
                    .build();

            assertThatThrownBy(() -> rules.validatePublication(goal))
                    .isInstanceOf(GoalInvalidParametersException.class)
                    .hasMessageContaining("target_amount");
        }
    }
}
