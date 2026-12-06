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
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Validates collective goal business rules, parameter cross-validations,
 * and maximum duration constraints (section 3.1, US-9465, D23, D31).
 */
@Component
@RequiredArgsConstructor
@SuppressWarnings("PMD.GodClass")
public class GoalRules {

    /** Field name for closes_at. */
    public static final String FIELD_CLOSES_AT = "closes_at";

    /** Field name for target_amount. */
    public static final String FIELD_TARGET_AMOUNT = "target_amount";

    /** Field name for contribution_mode. */
    public static final String FIELD_CONTRIBUTION_MODE = "contribution_mode";

    /** Field name for min_contribution. */
    public static final String FIELD_MIN_CONTRIBUTION = "min_contribution";

    /** Field name for max_per_student. */
    public static final String FIELD_MAX_PER_STUDENT = "max_per_student";

    /** Field name for fixed_amount. */
    public static final String FIELD_FIXED_AMOUNT = "fixed_amount";

    /** Field name for benefit_type. */
    public static final String FIELD_BENEFIT_TYPE = "benefit_type";

    /** Field name for reward_item. */
    public static final String FIELD_REWARD_ITEM = "reward_item";

    /** Field name for external_benefit. */
    public static final String FIELD_EXTERNAL_BENEFIT = "external_benefit";

    /** Configuration properties providing maximum goal duration. */
    private final GoalProperties goalProperties;

    /** Clock used to evaluate current time deterministically. */
    private final Clock clock;

    /**
     * Validates all cross-parameter rules and duration bounds for
     * creating a collective goal.
     *
     * @param request creation request payload
     * @throws GoalInvalidParametersException if parameters violate rules
     * @throws GoalDurationExceededException if closes_at exceeds duration
     */
    public void validateCreate(GoalCreateRequestDto request) {
        if (request == null) {
            throw new IllegalArgumentException("Goal creation request cannot be null");
        }

        List<FieldErrorApi> errors = new ArrayList<>();
        validateContributionParameters(
                request.contributionMode(),
                request.targetAmount(),
                request.minContribution(),
                request.maxPerStudent(),
                request.fixedAmount(),
                errors
        );

        validateBenefit(
                request.benefitType(),
                request.rewardItem(),
                request.externalBenefit(),
                errors
        );

        LocalDateTime now = LocalDateTime.now(clock);
        if (request.closesAt() == null) {
            errors.add(new FieldErrorApi(FIELD_CLOSES_AT,
                    "La fecha de cierre es obligatoria."));
        } else if (!request.closesAt().isAfter(now)) {
            errors.add(new FieldErrorApi(FIELD_CLOSES_AT,
                    "La fecha de cierre debe ser posterior a la fecha actual."));
        }

        if (!errors.isEmpty()) {
            throw new GoalInvalidParametersException(errors);
        }

        LocalDateTime publishedAt = Boolean.TRUE.equals(request.publish()) ? now : null;
        validateClosesAt(request.closesAt(), publishedAt);
    }

    /**
     * Validates target amount parameter.
     *
     * @param targetAmount goal total coin target
     * @param errors list to collect validation violations into
     */
    private void validateTargetAmount(BigDecimal targetAmount, List<FieldErrorApi> errors) {
        if (targetAmount == null) {
            errors.add(new FieldErrorApi(FIELD_TARGET_AMOUNT,
                    "El monto objetivo (target_amount) es obligatorio."));
        } else if (targetAmount.compareTo(BigDecimal.ZERO) <= 0) {
            errors.add(new FieldErrorApi(FIELD_TARGET_AMOUNT,
                    "El monto objetivo (target_amount) debe ser mayor a 0."));
        } else if (!isWholeCoin(targetAmount)) {
            errors.add(new FieldErrorApi(FIELD_TARGET_AMOUNT,
                    "El monto objetivo (target_amount) debe ser un número entero de monedas."));
        }
    }

    /**
     * Validates contribution mode parameters against target amount and
     * modality rules, collecting violations into the provided error list.
     *
     * @param mode contribution modality (FREE or FIXED)
     * @param targetAmount goal total coin target
     * @param minContribution optional minimum contribution in FREE mode
     * @param maxPerStudent optional maximum cumulative coins in FREE mode
     * @param fixedAmount fixed quota in FIXED mode
     * @param errors list to collect validation violations into
     */
    public void validateContributionParameters(
            GoalContributionMode mode,
            BigDecimal targetAmount,
            BigDecimal minContribution,
            BigDecimal maxPerStudent,
            BigDecimal fixedAmount,
            List<FieldErrorApi> errors
    ) {
        validateTargetAmount(targetAmount, errors);

        if (mode == null) {
            errors.add(new FieldErrorApi(FIELD_CONTRIBUTION_MODE,
                    "La modalidad de aporte (contribution_mode) es obligatoria."));
            return;
        }

        if (mode == GoalContributionMode.FREE) {
            validateFreeModeParameters(targetAmount, minContribution, maxPerStudent, fixedAmount, errors);
        } else if (mode == GoalContributionMode.FIXED) {
            validateFixedModeParameters(targetAmount, minContribution, maxPerStudent, fixedAmount, errors);
        }
    }

    /**
     * Validates FREE contribution mode parameters.
     *
     * @param targetAmount goal total coin target
     * @param minContribution optional minimum contribution
     * @param maxPerStudent optional maximum cumulative coins per student
     * @param fixedAmount fixed quota (prohibited)
     * @param errors list to collect violations into
     */
    private void validateFreeModeParameters(
            BigDecimal targetAmount,
            BigDecimal minContribution,
            BigDecimal maxPerStudent,
            BigDecimal fixedAmount,
            List<FieldErrorApi> errors
    ) {
        if (fixedAmount != null) {
            errors.add(new FieldErrorApi(FIELD_FIXED_AMOUNT,
                    "El monto fijo (fixed_amount) está prohibido en modalidad FREE."));
        }
        validateFreeMinContribution(targetAmount, minContribution, errors);
        validateFreeMaxPerStudent(minContribution, maxPerStudent, errors);
    }

    /**
     * Validates min_contribution in FREE mode.
     *
     * @param targetAmount goal total coin target
     * @param minContribution optional minimum contribution
     * @param errors list to collect violations into
     */
    private void validateFreeMinContribution(
            BigDecimal targetAmount,
            BigDecimal minContribution,
            List<FieldErrorApi> errors
    ) {
        if (minContribution == null) {
            return;
        }
        if (minContribution.compareTo(BigDecimal.ONE) < 0) {
            errors.add(new FieldErrorApi(FIELD_MIN_CONTRIBUTION,
                    "El monto mínimo de aporte (min_contribution) debe ser mayor o igual a 1."));
        } else if (!isWholeCoin(minContribution)) {
            errors.add(new FieldErrorApi(FIELD_MIN_CONTRIBUTION,
                    "El monto mínimo de aporte (min_contribution) debe ser un número entero de monedas."));
        }
        if (targetAmount != null && minContribution.compareTo(targetAmount) > 0) {
            errors.add(new FieldErrorApi(FIELD_MIN_CONTRIBUTION,
                    "El monto mínimo de aporte (min_contribution) no puede superar el monto objetivo (target_amount)."));
        }
    }

    /**
     * Validates max_per_student in FREE mode.
     *
     * @param minContribution optional minimum contribution
     * @param maxPerStudent optional maximum cumulative coins per student
     * @param errors list to collect violations into
     */
    private void validateFreeMaxPerStudent(
            BigDecimal minContribution,
            BigDecimal maxPerStudent,
            List<FieldErrorApi> errors
    ) {
        if (maxPerStudent == null) {
            return;
        }
        if (minContribution != null && maxPerStudent.compareTo(minContribution) < 0) {
            errors.add(new FieldErrorApi(FIELD_MAX_PER_STUDENT,
                    "El tope por estudiante (max_per_student) debe ser mayor o igual al aporte mínimo (min_contribution)."));
        } else if (minContribution == null && maxPerStudent.compareTo(BigDecimal.ONE) < 0) {
            errors.add(new FieldErrorApi(FIELD_MAX_PER_STUDENT,
                    "El tope por estudiante (max_per_student) debe ser mayor o igual a 1."));
        } else if (!isWholeCoin(maxPerStudent)) {
            errors.add(new FieldErrorApi(FIELD_MAX_PER_STUDENT,
                    "El tope por estudiante (max_per_student) debe ser un número entero de monedas."));
        }
    }

    /**
     * Validates FIXED contribution mode parameters.
     *
     * @param targetAmount goal total coin target
     * @param minContribution minimum contribution (prohibited)
     * @param maxPerStudent maximum cumulative coins (prohibited)
     * @param fixedAmount fixed quota (required)
     * @param errors list to collect violations into
     */
    private void validateFixedModeParameters(
            BigDecimal targetAmount,
            BigDecimal minContribution,
            BigDecimal maxPerStudent,
            BigDecimal fixedAmount,
            List<FieldErrorApi> errors
    ) {
        validateFixedAmount(targetAmount, fixedAmount, errors);
        if (minContribution != null) {
            errors.add(new FieldErrorApi(FIELD_MIN_CONTRIBUTION,
                    "El monto mínimo de aporte (min_contribution) está prohibido en modalidad FIXED."));
        }
        if (maxPerStudent != null) {
            errors.add(new FieldErrorApi(FIELD_MAX_PER_STUDENT,
                    "El tope por estudiante (max_per_student) está prohibido en modalidad FIXED."));
        }
    }

    /**
     * Validates fixed_amount in FIXED mode.
     *
     * @param targetAmount goal total coin target
     * @param fixedAmount fixed quota amount
     * @param errors list to collect violations into
     */
    private void validateFixedAmount(
            BigDecimal targetAmount,
            BigDecimal fixedAmount,
            List<FieldErrorApi> errors
    ) {
        if (fixedAmount == null) {
            errors.add(new FieldErrorApi(FIELD_FIXED_AMOUNT,
                    "El monto fijo (fixed_amount) es obligatorio en modalidad FIXED."));
            return;
        }
        if (fixedAmount.compareTo(BigDecimal.ONE) < 0) {
            errors.add(new FieldErrorApi(FIELD_FIXED_AMOUNT,
                    "El monto fijo (fixed_amount) debe ser mayor o igual a 1."));
        } else if (!isWholeCoin(fixedAmount)) {
            errors.add(new FieldErrorApi(FIELD_FIXED_AMOUNT,
                    "El monto fijo (fixed_amount) debe ser un número entero de monedas."));
        }
        if (targetAmount != null && fixedAmount.compareTo(targetAmount) > 0) {
            errors.add(new FieldErrorApi(FIELD_FIXED_AMOUNT,
                    "El monto fijo (fixed_amount) no puede superar el monto objetivo (target_amount)."));
        }
    }

    /**
     * Validates contribution mode parameters, throwing an exception if invalid.
     *
     * @param mode contribution modality (FREE or FIXED)
     * @param targetAmount goal total coin target
     * @param minContribution optional minimum contribution in FREE mode
     * @param maxPerStudent optional maximum cumulative coins in FREE mode
     * @param fixedAmount fixed quota in FIXED mode
     * @throws GoalInvalidParametersException if parameters are invalid
     */
    public void validateContributionParameters(
            GoalContributionMode mode,
            BigDecimal targetAmount,
            BigDecimal minContribution,
            BigDecimal maxPerStudent,
            BigDecimal fixedAmount
    ) {
        List<FieldErrorApi> errors = new ArrayList<>();
        validateContributionParameters(mode, targetAmount, minContribution, maxPerStudent, fixedAmount, errors);
        if (!errors.isEmpty()) {
            throw new GoalInvalidParametersException(errors);
        }
    }

    /**
     * Validates benefit type parameters according to exclusivity decision D31,
     * collecting violations into the provided error list.
     *
     * @param benefitType benefit category (ITEM or EXTERNAL)
     * @param rewardItem reward item specification
     * @param externalBenefit external benefit specification
     * @param errors list to collect validation violations into
     */
    public void validateBenefit(
            GoalBenefitType benefitType,
            GoalRewardItemDto rewardItem,
            GoalExternalBenefitDto externalBenefit,
            List<FieldErrorApi> errors
    ) {
        if (benefitType == null) {
            errors.add(new FieldErrorApi(FIELD_BENEFIT_TYPE,
                    "El tipo de beneficio (benefit_type) es obligatorio."));
            return;
        }

        if (benefitType == GoalBenefitType.ITEM) {
            if (rewardItem == null) {
                errors.add(new FieldErrorApi(FIELD_REWARD_ITEM,
                        "El ítem de recompensa (reward_item) es obligatorio cuando benefit_type es ITEM."));
            }
            if (externalBenefit != null) {
                errors.add(new FieldErrorApi(FIELD_EXTERNAL_BENEFIT,
                        "El beneficio externo (external_benefit) está prohibido cuando benefit_type es ITEM."));
            }
        } else if (benefitType == GoalBenefitType.EXTERNAL) {
            if (externalBenefit == null) {
                errors.add(new FieldErrorApi(FIELD_EXTERNAL_BENEFIT,
                        "El beneficio externo (external_benefit) es obligatorio cuando benefit_type es EXTERNAL."));
            }
            if (rewardItem != null) {
                errors.add(new FieldErrorApi(FIELD_REWARD_ITEM,
                        "El ítem de recompensa (reward_item) está prohibido cuando benefit_type es EXTERNAL."));
            }
        }
    }

    /**
     * Validates benefit type parameters according to exclusivity decision D31,
     * throwing an exception if invalid.
     *
     * @param benefitType benefit category (ITEM or EXTERNAL)
     * @param rewardItem reward item specification
     * @param externalBenefit external benefit specification
     * @throws GoalInvalidParametersException if benefit parameters are invalid
     */
    public void validateBenefit(
            GoalBenefitType benefitType,
            GoalRewardItemDto rewardItem,
            GoalExternalBenefitDto externalBenefit
    ) {
        List<FieldErrorApi> errors = new ArrayList<>();
        validateBenefit(benefitType, rewardItem, externalBenefit, errors);
        if (!errors.isEmpty()) {
            throw new GoalInvalidParametersException(errors);
        }
    }

    /**
     * Validates that the closing deadline is strictly in the future and does
     * not exceed the maximum permitted duration calculated from reference (D23).
     *
     * @param closesAt closing deadline timestamp
     * @param publishedAt publication timestamp, or null when unpublished
     * @throws GoalInvalidParametersException if closes_at is not in the future
     * @throws GoalDurationExceededException if closes_at exceeds max duration
     */
    public void validateClosesAt(LocalDateTime closesAt, LocalDateTime publishedAt) {
        if (closesAt == null) {
            throw new GoalInvalidParametersException(FIELD_CLOSES_AT,
                    "La fecha de cierre es obligatoria.");
        }
        LocalDateTime now = LocalDateTime.now(clock);
        if (!closesAt.isAfter(now)) {
            throw new GoalInvalidParametersException(FIELD_CLOSES_AT,
                    "La fecha de cierre debe ser posterior a la fecha actual.");
        }
        LocalDateTime referenceTime = publishedAt != null ? publishedAt : now;
        LocalDateTime maxClosesAt = referenceTime.plus(goalProperties.getMaxDuration());
        if (closesAt.isAfter(maxClosesAt)) {
            throw new GoalDurationExceededException(FIELD_CLOSES_AT,
                    String.format("La fecha de cierre no puede superar la duración máxima permitida (%s).",
                            goalProperties.getMaxDuration()), goalProperties.getMaxDuration().toString());
        }
        // A hold requested now lives until closes_at plus the margin.
        if (HoldTtl.exceeds(HoldTtl.seconds(now, closesAt, goalProperties.getHoldTtlMargin()),
                goalProperties.getHoldMaxTtl())) {
            throw new GoalDurationExceededException(FIELD_CLOSES_AT,
                    String.format("La fecha de cierre y el margen de reserva superan el tiempo máximo de reserva permitido (%s).",
                            goalProperties.getHoldMaxTtl()), goalProperties.getHoldMaxTtl().toString());
        }
    }

    /**
     * Validates that the closing deadline is in the future and within max
     * duration relative to current clock time.
     *
     * @param closesAt closing deadline timestamp
     * @throws GoalInvalidParametersException if closes_at is not in future
     * @throws GoalDurationExceededException if closes_at exceeds max duration
     */
    public void validateClosesAt(LocalDateTime closesAt) {
        validateClosesAt(closesAt, null);
    }

    /**
     * Revalidates closing deadline upon publishing a goal against the actual
     * publication timestamp and current clock time (D23).
     *
     * @param closesAt closing deadline timestamp
     * @param publishedAt actual publication timestamp
     * @throws GoalInvalidParametersException if closes_at not in future
     * @throws GoalDurationExceededException if closes_at exceeds max duration
     */
    public void validatePublication(LocalDateTime closesAt, LocalDateTime publishedAt) {
        validateClosesAt(closesAt, publishedAt);
    }

    /**
     * Revalidates closing deadline of a goal entity upon publication against
     * actual publication timestamp.
     *
     * @param goal collective goal entity being published
     * @param publishedAt actual publication timestamp
     * @throws IllegalArgumentException if goal is null
     * @throws GoalInvalidParametersException if closes_at not in future
     * @throws GoalDurationExceededException if closes_at exceeds max duration
     */
    public void validatePublication(GoalEntity goal, LocalDateTime publishedAt) {
        if (goal == null) {
            throw new IllegalArgumentException("Goal entity cannot be null");
        }
        if (!isWholeCoin(goal.getTargetAmount())) {
            throw new GoalInvalidParametersException(FIELD_TARGET_AMOUNT,
                    "El monto objetivo (target_amount) debe ser un número entero de monedas.");
        }
        validatePublication(goal.getClosesAt(), publishedAt);
    }

    /**
     * Revalidates closing deadline of a goal entity upon publication using
     * the current clock time.
     *
     * @param goal collective goal entity being published
     * @throws IllegalArgumentException if goal is null
     * @throws GoalInvalidParametersException if closes_at not in future
     * @throws GoalDurationExceededException if closes_at exceeds max duration
     */
    public void validatePublication(GoalEntity goal) {
        validatePublication(goal, LocalDateTime.now(clock));
    }

    /**
     * Checks whether an amount has no fractional part.
     *
     * @param amount monetary amount
     * @return true if amount is null or has no fractional part
     */
    private boolean isWholeCoin(BigDecimal amount) {
        return amount == null || amount.stripTrailingZeros().scale() <= 0;
    }
}
