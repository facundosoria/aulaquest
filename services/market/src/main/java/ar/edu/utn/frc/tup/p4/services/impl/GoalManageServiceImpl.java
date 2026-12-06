package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.configs.GoalProperties;
import ar.edu.utn.frc.tup.p4.dtos.bank.HoldExpiryExtendRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalCreateRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalUpdateRequestDto;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.exceptions.GoalEditNotAllowedException;
import ar.edu.utn.frc.tup.p4.exceptions.GoalInvalidParametersException;
import ar.edu.utn.frc.tup.p4.exceptions.GoalNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.GoalNotOpenException;
import ar.edu.utn.frc.tup.p4.mappers.GoalMapper;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.models.goals.GoalRewardItemSnapshot;
import ar.edu.utn.frc.tup.p4.repositories.GoalRepository;
import ar.edu.utn.frc.tup.p4.services.GoalClosureService;
import ar.edu.utn.frc.tup.p4.services.GoalManageService;
import ar.edu.utn.frc.tup.p4.services.GoalNotificationPublisher;
import ar.edu.utn.frc.tup.p4.services.GoalSettlementTrigger;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

/**
 * Implementation of {@link GoalManageService} managing lifecycle, creation,
 * publication, logical discarding, and partial updates for collective goals
 * (US-9465, Taiga #9499).
 */
@Service
@Transactional
@RequiredArgsConstructor
@SuppressWarnings("PMD.GodClass")
public class GoalManageServiceImpl implements GoalManageService {

    /** Repository for collective goals. */
    private final GoalRepository goalRepository;

    /** Business validation rules for collective goals. */
    private final GoalRules goalRules;

    /** Resolver for copying reward items from offers or base templates. */
    private final GoalRewardItemResolver goalRewardItemResolver;

    /** Settlement trigger when confirmed coins reach goal target. */
    private final GoalSettlementTrigger goalSettlementTrigger;

    /** Publisher for goal notification intents. */
    private final GoalNotificationPublisher goalNotificationPublisher;

    /** Mapper transforming entities to response DTOs. */
    private final GoalMapper goalMapper;

    /** Client for issuing hold commands to Banco. */
    private final BankHoldClient bankHoldClient;

    /** Configuration properties for collective goals. */
    private final GoalProperties goalProperties;

    /** Injected clock for deterministic temporal evaluation. */
    private final Clock clock;

    /** Service handling goal closure and cancellation with hold releases. */
    private final GoalClosureService goalClosureService;

    /**
     * {@inheritDoc}
     */
    @Override
    public GoalResponseDto create(UUID organizationId, String courseId, String professorId,
                                  GoalCreateRequestDto dto) {
        requireNonBlankCourse(courseId);
        if (professorId == null || professorId.isBlank()) {
            throw new IllegalArgumentException("El identificador del profesor no puede ser nulo o vacío.");
        }
        if (dto == null) {
            throw new IllegalArgumentException("El payload de creación de la meta no puede ser nulo.");
        }

        goalRules.validateCreate(dto);

        GoalEntity goal = GoalEntity.builder()
                .organizationId(organizationId)
                .goalRef(UUID.randomUUID())
                .courseId(courseId)
                .professorId(professorId)
                .title(dto.title())
                .description(dto.description())
                .benefitType(dto.benefitType())
                .targetAmount(dto.targetAmount())
                .committedAmount(BigDecimal.ZERO)
                .confirmedAmount(BigDecimal.ZERO)
                .contributorsCount(0)
                .contributionMode(dto.contributionMode())
                .minContribution(dto.minContribution())
                .maxPerStudent(dto.maxPerStudent())
                .fixedAmount(dto.fixedAmount())
                .onFailure(dto.onFailure() != null ? dto.onFailure() : GoalFailurePolicy.REFUND)
                .closesAt(dto.closesAt())
                .status(GoalStatus.DRAFT)
                .deleted(Boolean.FALSE)
                .build();

        if (dto.benefitType() == GoalBenefitType.ITEM) {
            GoalRewardItemSnapshot snapshot =
                    goalRewardItemResolver.resolve(organizationId, courseId, dto.rewardItem());
            snapshot.applyTo(goal);
        } else if (dto.benefitType() == GoalBenefitType.EXTERNAL) {
            goal.setExternalBenefitTitle(dto.externalBenefit().title());
            goal.setExternalBenefitDescription(dto.externalBenefit().description());
            goal.setExternalBenefitIcon(dto.externalBenefit().icon());
        }

        if (Boolean.TRUE.equals(dto.publish())) {
            goal.publish(LocalDateTime.now(clock));
        }

        GoalEntity saved = goalRepository.save(goal);
        if (saved.getStatus() == GoalStatus.OPEN) {
            goalNotificationPublisher.goalPublished(saved);
        }
        return goalMapper.toDto(saved);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public GoalResponseDto publish(UUID organizationId, String courseId, Long goalId) {
        GoalEntity goal = findGoal(organizationId, courseId, goalId);

        if (goal.getStatus() != GoalStatus.DRAFT) {
            throw new GoalEditNotAllowedException(String.format(
                    "Solo se pueden publicar metas en estado borrador (DRAFT). La meta actual está en estado '%s'.",
                    goal.getStatus()));
        }

        LocalDateTime now = LocalDateTime.now(clock);
        goalRules.validatePublication(goal, now);
        goal.publish(now);

        GoalEntity saved = goalRepository.save(goal);
        goalNotificationPublisher.goalPublished(saved);
        return goalMapper.toDto(saved);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void discard(UUID organizationId, String courseId, Long goalId) {
        GoalEntity goal = findGoal(organizationId, courseId, goalId);

        if (goal.getStatus() != GoalStatus.DRAFT) {
            throw new GoalEditNotAllowedException(String.format(
                    "Solo se pueden descartar metas en estado borrador (DRAFT). La meta actual está en estado '%s'.",
                    goal.getStatus()));
        }

        goal.discard();
        goalRepository.save(goal);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public GoalResponseDto update(UUID organizationId, String courseId, Long goalId, GoalUpdateRequestDto dto) {
        if (dto == null) {
            throw new IllegalArgumentException("El payload de actualización no puede ser nulo.");
        }

        GoalEntity goal = findGoalForUpdate(organizationId, courseId, goalId);

        if (goal.getStatus() != GoalStatus.DRAFT && goal.getStatus() != GoalStatus.OPEN) {
            throw new GoalEditNotAllowedException(String.format(
                    "No se puede editar una meta en estado '%s'.", goal.getStatus()));
        }

        if (dto.closesAt() != null && goal.getPendingClosesAt() != null) {
            throw new GoalEditNotAllowedException(GoalRules.FIELD_CLOSES_AT,
                    "Ya existe una extensión de fecha de cierre pendiente para esta meta.");
        }

        boolean hasContributions = goal.getCommittedAmount() != null
                && goal.getCommittedAmount().compareTo(BigDecimal.ZERO) > 0;
        boolean wasDraft = goal.getStatus() == GoalStatus.DRAFT;

        if (goal.getStatus() == GoalStatus.DRAFT || !hasContributions) {
            updateDraftOrOpenWithoutContributions(goal, dto, courseId);
        } else {
            updateOpenWithContributions(goal, dto);
        }

        GoalEntity saved = goalRepository.save(goal);
        if (wasDraft && saved.getStatus() == GoalStatus.OPEN) {
            goalNotificationPublisher.goalPublished(saved);
        }
        return goalMapper.toDto(saved);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public GoalResponseDto cancel(UUID organizationId, String courseId, Long goalId) {
        GoalEntity goal = findGoal(organizationId, courseId, goalId);

        if (goal.getStatus() != GoalStatus.OPEN) {
            throw new GoalNotOpenException(String.format(
                    "Solo se pueden cancelar metas en estado 'OPEN'. La meta actual está en estado '%s'.",
                    goal.getStatus()));
        }

        goalClosureService.cancel(goal);
        return goalMapper.toDto(goal);
    }

    /**
     * Applies updates to a goal in DRAFT status or OPEN status without any
     * student contributions, allowing full re-validation of parameters.
     * When extending the closing deadline of an OPEN goal, previously
     * recorded closing-soon notifications are reset via
     * {@link GoalEntity#rescheduleClosesAt(LocalDateTime)}
     * (US-9479 T03 / Task-9561).
     *
     * @param goal target goal entity
     * @param dto update payload
     * @param courseId course cohort identifier
     */
    private void updateDraftOrOpenWithoutContributions(
            GoalEntity goal, GoalUpdateRequestDto dto, String courseId) {
        if (dto.title() != null) {
            goal.setTitle(dto.title());
        }
        if (dto.description() != null) {
            goal.setDescription(dto.description());
        }
        if (dto.onFailure() != null) {
            goal.setOnFailure(dto.onFailure());
        }

        applyContributionUpdatesWithoutContributions(goal, dto);
        applyBenefitUpdatesWithoutContributions(goal, dto, courseId);

        if (dto.closesAt() != null) {
            goalRules.validateClosesAt(dto.closesAt(), goal.getPublishedAt());
            goal.rescheduleClosesAt(dto.closesAt());
        }

        if (Boolean.TRUE.equals(dto.publish()) && goal.getStatus() == GoalStatus.DRAFT) {
            LocalDateTime now = LocalDateTime.now(clock);
            goalRules.validatePublication(goal, now);
            goal.publish(now);
        }
    }

    /**
     * Resolves and updates contribution mode and amount parameters when no
     * contributions exist yet.
     *
     * @param goal target goal entity
     * @param dto update payload
     */
    private void applyContributionUpdatesWithoutContributions(GoalEntity goal, GoalUpdateRequestDto dto) {
        if (!hasContributionParameterUpdates(dto)) {
            return;
        }

        GoalContributionMode mode = dto.contributionMode() != null
                ? dto.contributionMode() : goal.getContributionMode();
        BigDecimal target = dto.targetAmount() != null
                ? dto.targetAmount() : goal.getTargetAmount();

        ContributionBounds bounds = resolveBoundsForMode(goal, dto, mode);

        goalRules.validateContributionParameters(mode, target, bounds.min(), bounds.max(), bounds.fixed());
        goal.setContributionMode(mode);
        goal.setTargetAmount(target);
        goal.setMinContribution(bounds.min());
        goal.setMaxPerStudent(bounds.max());
        goal.setFixedAmount(bounds.fixed());
    }

    /**
     * Checks if any contribution mode or amount parameter is present
     * in the DTO.
     *
     * @param dto update payload
     * @return true if any contribution parameter was provided
     */
    private boolean hasContributionParameterUpdates(GoalUpdateRequestDto dto) {
        return dto.contributionMode() != null
                || dto.targetAmount() != null
                || dto.minContribution() != null
                || dto.maxPerStudent() != null
                || dto.fixedAmount() != null;
    }

    /**
     * Holds resolved amount bounds for a contribution mode.
     *
     * @param min minimum contribution
     * @param max maximum per student
     * @param fixed fixed quota
     */
    private record ContributionBounds(BigDecimal min, BigDecimal max, BigDecimal fixed) {
    }

    /**
     * Resolves effective bounds depending on whether mode is FIXED or FREE.
     *
     * @param goal current goal entity
     * @param dto update payload
     * @param mode target contribution modality
     * @return effective bounds
     */
    private ContributionBounds resolveBoundsForMode(
            GoalEntity goal, GoalUpdateRequestDto dto, GoalContributionMode mode) {
        if (mode == GoalContributionMode.FIXED) {
            BigDecimal fixed = dto.fixedAmount() != null ? dto.fixedAmount() : goal.getFixedAmount();
            return new ContributionBounds(null, null, fixed);
        }
        BigDecimal min = dto.minContribution() != null ? dto.minContribution() : goal.getMinContribution();
        BigDecimal max = dto.maxPerStudent() != null ? dto.maxPerStudent() : goal.getMaxPerStudent();
        return new ContributionBounds(min, max, null);
    }

    /**
     * Resolves and updates benefit type and item/external benefit fields when
     * no contributions exist yet.
     *
     * @param goal target goal entity
     * @param dto update payload
     * @param courseId course cohort identifier
     */
    private void applyBenefitUpdatesWithoutContributions(
            GoalEntity goal, GoalUpdateRequestDto dto, String courseId) {
        GoalBenefitType effectiveType = dto.benefitType() != null ? dto.benefitType() : goal.getBenefitType();
        boolean benefitChanged = dto.benefitType() != null
                || dto.rewardItem() != null
                || dto.externalBenefit() != null;

        if (!benefitChanged) {
            return;
        }

        if (effectiveType == GoalBenefitType.ITEM) {
            updateItemBenefitWithoutContributions(goal, dto, courseId);
        } else if (effectiveType == GoalBenefitType.EXTERNAL) {
            updateExternalBenefitWithoutContributions(goal, dto);
        }
    }

    /**
     * Updates an ITEM benefit configuration on a goal without contributions.
     *
     * @param goal target goal entity
     * @param dto update payload
     * @param courseId course cohort identifier
     */
    private void updateItemBenefitWithoutContributions(
            GoalEntity goal, GoalUpdateRequestDto dto, String courseId) {
        if (dto.externalBenefit() != null) {
            goalRules.validateBenefit(GoalBenefitType.ITEM, dto.rewardItem(), dto.externalBenefit());
        }
        if (dto.rewardItem() != null) {
            GoalRewardItemSnapshot snapshot =
                    goalRewardItemResolver.resolve(goal.getOrganizationId(), courseId, dto.rewardItem());
            snapshot.applyTo(goal);
        } else if (dto.benefitType() != null && goal.getBenefitType() != GoalBenefitType.ITEM) {
            goalRules.validateBenefit(GoalBenefitType.ITEM, null, null);
        }
        goal.setExternalBenefitTitle(null);
        goal.setExternalBenefitDescription(null);
        goal.setExternalBenefitIcon(null);
        goal.setBenefitType(GoalBenefitType.ITEM);
    }

    /**
     * Updates an EXTERNAL benefit configuration on a goal without
     * contributions.
     *
     * @param goal target goal entity
     * @param dto update payload
     */
    private void updateExternalBenefitWithoutContributions(GoalEntity goal, GoalUpdateRequestDto dto) {
        if (dto.rewardItem() != null) {
            goalRules.validateBenefit(GoalBenefitType.EXTERNAL, dto.rewardItem(), dto.externalBenefit());
        }
        if (dto.externalBenefit() != null) {
            goal.setExternalBenefitTitle(dto.externalBenefit().title());
            goal.setExternalBenefitDescription(dto.externalBenefit().description());
            goal.setExternalBenefitIcon(dto.externalBenefit().icon());
        } else if (dto.benefitType() != null && goal.getBenefitType() != GoalBenefitType.EXTERNAL) {
            goalRules.validateBenefit(GoalBenefitType.EXTERNAL, null, null);
        }
        clearItemFields(goal);
        goal.setBenefitType(GoalBenefitType.EXTERNAL);
    }

    /**
     * Clears item snapshot fields from the goal entity.
     *
     * @param goal target goal entity
     */
    private void clearItemFields(GoalEntity goal) {
        goal.setSourceOfferId(null);
        goal.setTemplateId(null);
        goal.setItemType(null);
        goal.setItemName(null);
        goal.setItemDescription(null);
        goal.setItemConfiguration(null);
    }

    /**
     * Updates an OPEN goal that has already received student contributions,
     * strictly enforcing student-protection invariants (D12).
     *
     * @param goal target goal entity
     * @param dto update payload
     */
    private void updateOpenWithContributions(GoalEntity goal, GoalUpdateRequestDto dto) {
        validateImmutableFieldsWithContributions(goal, dto);

        if (dto.title() != null) {
            goal.setTitle(dto.title());
        }
        if (dto.description() != null) {
            goal.setDescription(dto.description());
        }

        applyOnFailureUpdateWithContributions(goal, dto);
        applyMinContributionUpdateWithContributions(goal, dto);
        applyMaxPerStudentUpdateWithContributions(goal, dto);
        applyTargetAmountUpdateWithContributions(goal, dto);
        applyClosesAtUpdateWithContributions(goal, dto);
    }

    /**
     * Validates that immutable fields are not modified when
     * contributions exist.
     *
     * @param goal target goal entity
     * @param dto update payload
     */
    private void validateImmutableFieldsWithContributions(GoalEntity goal, GoalUpdateRequestDto dto) {
        if (dto.benefitType() != null && dto.benefitType() != goal.getBenefitType()) {
            throw new GoalEditNotAllowedException(GoalRules.FIELD_BENEFIT_TYPE,
                    "No se puede modificar benefit_type en una meta con aportes.");
        }
        if (dto.rewardItem() != null) {
            throw new GoalEditNotAllowedException(GoalRules.FIELD_REWARD_ITEM,
                    "No se puede modificar el ítem de recompensa en una meta con aportes.");
        }
        if (dto.externalBenefit() != null) {
            throw new GoalEditNotAllowedException(GoalRules.FIELD_EXTERNAL_BENEFIT,
                    "No se puede modificar el beneficio externo en una meta con aportes.");
        }
        if (dto.contributionMode() != null && dto.contributionMode() != goal.getContributionMode()) {
            throw new GoalEditNotAllowedException(GoalRules.FIELD_CONTRIBUTION_MODE,
                    "No se puede modificar la modalidad de aporte (contribution_mode) en una meta con aportes.");
        }
        if (dto.fixedAmount() != null && (goal.getFixedAmount() == null
                || dto.fixedAmount().compareTo(goal.getFixedAmount()) != 0)) {
            throw new GoalEditNotAllowedException(GoalRules.FIELD_FIXED_AMOUNT,
                    "No se puede modificar el monto fijo (fixed_amount) en una meta con aportes.");
        }
    }

    /**
     * Handles closes_at extension update for an OPEN goal with contributions
     * (US-9477, rule D20).
     *
     * @param goal target goal entity
     * @param dto update payload
     */
    private void applyClosesAtUpdateWithContributions(GoalEntity goal, GoalUpdateRequestDto dto) {
        if (dto.closesAt() == null) {
            return;
        }
        if (!dto.closesAt().isAfter(goal.getClosesAt())) {
            throw new GoalEditNotAllowedException(GoalRules.FIELD_CLOSES_AT,
                    "No se puede modificar la fecha de cierre a una fecha anterior o igual a la actual en una meta con aportes.");
        }
        if (goal.getPendingClosesAt() != null) {
            throw new GoalEditNotAllowedException(GoalRules.FIELD_CLOSES_AT,
                    "Ya existe una extensión de fecha de cierre pendiente para esta meta.");
        }
        goalRules.validateClosesAt(dto.closesAt(), goal.getPublishedAt());

        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        goal.requestClosesAtExtension(dto.closesAt(), now);

        LocalDateTime newExpiresAtLocal = dto.closesAt().plus(goalProperties.getHoldTtlMargin());
        Instant newExpiresAt = newExpiresAtLocal.toInstant(ZoneOffset.UTC);

        bankHoldClient.extendHoldsExpiry(
                SagaRouting.goal(goal.getId(), goal.getCourseId(), goal.bankOrderId(), goal.getOrganizationId()),
                new HoldExpiryExtendRequestDto(goal.bankOrderId(), goal.getCourseId(), newExpiresAt)
        );
    }

    /**
     * Applies failure policy update with contributions (only
     * FORFEIT to REFUND).
     *
     * @param goal target goal entity
     * @param dto update payload
     */
    private void applyOnFailureUpdateWithContributions(GoalEntity goal, GoalUpdateRequestDto dto) {
        if (dto.onFailure() == null || dto.onFailure() == goal.getOnFailure()) {
            return;
        }
        if (goal.getOnFailure() == GoalFailurePolicy.FORFEIT && dto.onFailure() == GoalFailurePolicy.REFUND) {
            goal.setOnFailure(GoalFailurePolicy.REFUND);
        } else {
            throw new GoalEditNotAllowedException("on_failure",
                    "La política ante fallo (on_failure) solo puede modificarse de FORFEIT a REFUND cuando la meta tiene aportes.");
        }
    }

    /**
     * Applies minimum contribution update with contributions (only downward).
     *
     * @param goal target goal entity
     * @param dto update payload
     */
    private void applyMinContributionUpdateWithContributions(GoalEntity goal, GoalUpdateRequestDto dto) {
        if (dto.minContribution() == null) {
            return;
        }
        if (goal.getMinContribution() == null) {
            throw new GoalEditNotAllowedException(GoalRules.FIELD_MIN_CONTRIBUTION,
                    "No se puede agregar un aporte mínimo a una meta que no lo tenía cuando ya tiene aportes.");
        }
        if (dto.minContribution().compareTo(goal.getMinContribution()) > 0) {
            throw new GoalEditNotAllowedException(GoalRules.FIELD_MIN_CONTRIBUTION,
                    "El monto mínimo de aporte (min_contribution) solo puede reducirse en una meta con aportes.");
        }
        BigDecimal effectiveTarget = dto.targetAmount() != null ? dto.targetAmount() : goal.getTargetAmount();
        if (dto.minContribution().compareTo(BigDecimal.ONE) < 0) {
            throw new GoalInvalidParametersException(GoalRules.FIELD_MIN_CONTRIBUTION,
                    "El monto mínimo de aporte (min_contribution) debe ser mayor o igual a 1.");
        }
        if (effectiveTarget != null && dto.minContribution().compareTo(effectiveTarget) > 0) {
            throw new GoalInvalidParametersException(GoalRules.FIELD_MIN_CONTRIBUTION,
                    "El monto mínimo de aporte (min_contribution) no puede superar el monto objetivo (target_amount).");
        }
        goal.setMinContribution(dto.minContribution());
    }

    /**
     * Applies max contribution per student update with contributions.
     * Only upward adjustments are allowed.
     *
     * @param goal target goal entity
     * @param dto update payload
     */
    private void applyMaxPerStudentUpdateWithContributions(GoalEntity goal, GoalUpdateRequestDto dto) {
        if (dto.maxPerStudent() == null) {
            return;
        }
        if (goal.getMaxPerStudent() == null) {
            throw new GoalEditNotAllowedException(GoalRules.FIELD_MAX_PER_STUDENT,
                    "No se puede restringir el tope por estudiante en una meta sin tope cuando ya tiene aportes.");
        }
        if (dto.maxPerStudent().compareTo(goal.getMaxPerStudent()) < 0) {
            throw new GoalEditNotAllowedException(GoalRules.FIELD_MAX_PER_STUDENT,
                    "El tope por estudiante (max_per_student) solo puede aumentarse en una meta con aportes.");
        }
        BigDecimal effectiveMin = dto.minContribution() != null ? dto.minContribution() : goal.getMinContribution();
        if (effectiveMin != null && dto.maxPerStudent().compareTo(effectiveMin) < 0) {
            throw new GoalInvalidParametersException(GoalRules.FIELD_MAX_PER_STUDENT,
                    "El tope por estudiante (max_per_student) debe ser mayor o igual al aporte mínimo (min_contribution).");
        }
        goal.setMaxPerStudent(dto.maxPerStudent());
    }

    /**
     * Applies target amount update with contributions (downward only).
     * Must be greater than or equal to committed coins.
     * Invokes settlement trigger if new target equals confirmed coins.
     *
     * @param goal target goal entity
     * @param dto update payload
     */
    private void applyTargetAmountUpdateWithContributions(GoalEntity goal, GoalUpdateRequestDto dto) {
        if (dto.targetAmount() == null) {
            return;
        }
        if (dto.targetAmount().compareTo(goal.getTargetAmount()) > 0) {
            throw new GoalEditNotAllowedException(GoalRules.FIELD_TARGET_AMOUNT,
                    "El monto objetivo (target_amount) solo puede reducirse en una meta con aportes.");
        }
        if (goal.getCommittedAmount() != null && dto.targetAmount().compareTo(goal.getCommittedAmount()) < 0) {
            throw new GoalEditNotAllowedException(GoalRules.FIELD_TARGET_AMOUNT,
                    "El monto objetivo (target_amount) no puede ser inferior al monto comprometido.");
        }
        BigDecimal effectiveMin = dto.minContribution() != null ? dto.minContribution() : goal.getMinContribution();
        if (effectiveMin != null && effectiveMin.compareTo(dto.targetAmount()) > 0) {
            throw new GoalInvalidParametersException(GoalRules.FIELD_MIN_CONTRIBUTION,
                    "El monto mínimo de aporte (min_contribution) no puede superar el monto objetivo (target_amount).");
        }

        goal.setTargetAmount(dto.targetAmount());

        BigDecimal confirmed = goal.getConfirmedAmount() != null ? goal.getConfirmedAmount() : BigDecimal.ZERO;
        if (goal.getTargetAmount().compareTo(confirmed) == 0) {
            goalSettlementTrigger.onTargetReached(goal);
        }
    }

    /**
     * Resolves a non-deleted goal entity belonging to the course cohort.
     *
     * @param organizationId organization the goal must belong to
     * @param courseId course cohort identifier
     * @param goalId unique goal identifier
     * @return the resolved goal entity
     * @throws GoalNotFoundException if goal does not exist, belongs to another
     *         organization or course, or is soft-deleted
     */
    private GoalEntity findGoal(UUID organizationId, String courseId, Long goalId) {
        requireNonBlankCourse(courseId);
        if (goalId == null) {
            throw new IllegalArgumentException("El identificador de la meta no puede ser nulo.");
        }
        return goalRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(organizationId, goalId, courseId)
                .orElseThrow(() -> new GoalNotFoundException(
                        String.format("La meta colectiva con id '%s' no existe en el curso '%s'.", goalId, courseId)));
    }

    /**
     * Resolves and locks a non-deleted goal of the course (US-9474 T01), so
     * a lowered target and a concurrent hold answer see the same amounts
     * before the settlement trigger.
     *
     * @param organizationId organization the goal must belong to
     * @param courseId course cohort identifier
     * @param goalId unique goal identifier
     * @return the locked goal entity
     * @throws GoalNotFoundException if goal does not exist, belongs to another
     *         organization or course, or is soft-deleted
     */
    private GoalEntity findGoalForUpdate(UUID organizationId, String courseId, Long goalId) {
        requireNonBlankCourse(courseId);
        if (goalId == null) {
            throw new IllegalArgumentException("El identificador de la meta no puede ser nulo.");
        }
        return goalRepository.findByIdAndCourseIdAndDeletedFalseForUpdate(organizationId, goalId, courseId)
                .orElseThrow(() -> new GoalNotFoundException(
                        String.format("La meta colectiva con id '%s' no existe en el curso '%s'.", goalId, courseId)));
    }

    /**
     * Validates that courseId is not null or blank.
     *
     * @param courseId course cohort identifier
     */
    private void requireNonBlankCourse(String courseId) {
        if (courseId == null || courseId.isBlank()) {
            throw new IllegalArgumentException("El identificador del curso no puede ser nulo o vacío.");
        }
    }
}
