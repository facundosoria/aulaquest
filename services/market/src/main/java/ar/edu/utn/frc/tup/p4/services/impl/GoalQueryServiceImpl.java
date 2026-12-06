package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalContributorDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalContributorSummaryDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalContributorsDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalContributorsSummaryDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalMyContributionDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalNonContributorDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalProfessorViewDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalRejectedIncreaseDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalStudentViewDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalSummaryDto;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.GoalNotFoundException;
import ar.edu.utn.frc.tup.p4.mappers.GoalMapper;
import ar.edu.utn.frc.tup.p4.models.CohortStudent;
import ar.edu.utn.frc.tup.p4.models.CohortStudentRoster;
import ar.edu.utn.frc.tup.p4.models.GoalListQuery;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.repositories.GoalContributionRepository;
import ar.edu.utn.frc.tup.p4.repositories.GoalListSpecification;
import ar.edu.utn.frc.tup.p4.repositories.GoalRepository;
import ar.edu.utn.frc.tup.p4.services.GoalQueryService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Default {@link GoalQueryService}: applies the student and professor
 * visibility rules and computes progress, remaining time and the student's
 * remaining allowance (US-9478).
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.GodClass") // one read facade over the goal and contribution rows; splitting it adds nothing
public class GoalQueryServiceImpl implements GoalQueryService {

    /**
     * Statuses a student may see. DRAFT is never listed; FORFEITING is kept so a
     * goal does not vanish while its loss is being charged before it becomes FAILED.
     */
    private static final Set<GoalStatus> STUDENT_VISIBLE_STATUSES = Collections.unmodifiableSet(EnumSet.of(
            GoalStatus.OPEN, GoalStatus.SETTLING, GoalStatus.FUNDED,
            GoalStatus.FORFEITING, GoalStatus.FAILED, GoalStatus.CANCELLED));

    /** Upper bound of the progress percentage. */
    private static final int FULL_PROGRESS = 100;

    /** Logger instance for this service. */
    private static final Logger LOGGER = LoggerFactory.getLogger(GoalQueryServiceImpl.class);

    /**
     * Contribution statuses that hold confirmed coins. HOLD_REQUESTED is still in
     * flight, REJECTED never held coins and RELEASED gave them back.
     * GoalContributorsResourceSignal reads it to signal table changes.
     */
    static final Set<GoalContributionStatus> CONTRIBUTOR_STATUSES = Collections.unmodifiableSet(
            EnumSet.of(GoalContributionStatus.HELD, GoalContributionStatus.INCREASE_REQUESTED,
                    GoalContributionStatus.CHARGED));

    /** Goal persistence. */
    private final GoalRepository goalRepository;

    /** Contribution persistence. */
    private final GoalContributionRepository goalContributionRepository;

    /** Mapper for the reward item and the external benefit. */
    private final GoalMapper goalMapper;

    /** Clock used to compute the remaining time. */
    private final Clock clock;

    /** Client of Cursos, for the students who did not contribute. */
    private final CourseCohortClient courseCohortClient;

    /** {@inheritDoc} */
    @Override
    @Transactional(readOnly = true)
    public Page<GoalSummaryDto> listFiltered(UUID organizationId, String courseId, GoalListQuery filter,
                                             boolean studentView, Pageable pageable) {
        return goalRepository.findAll(
                        GoalListSpecification.matching(organizationId, courseId, filter, studentView), pageable)
                .map(goal -> goalMapper.toSummary(goal, progressPercent(goal), remainingSeconds(goal)));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(readOnly = true)
    public Page<GoalSummaryDto> listForStudent(UUID organizationId, String courseId, GoalStatus status,
                                               Pageable pageable) {
        if (status == null) {
            return goalRepository.findByOrganizationIdAndCourseIdAndStatusInAndDeletedFalse(
                    organizationId, courseId, STUDENT_VISIBLE_STATUSES, pageable)
                    .map(goal -> goalMapper.toSummary(goal, progressPercent(goal), remainingSeconds(goal)));
        }
        if (!STUDENT_VISIBLE_STATUSES.contains(status)) {
            return Page.empty(pageable);
        }
        return goalRepository.findByOrganizationIdAndCourseIdAndStatusAndDeletedFalse(
                        organizationId, courseId, status, pageable)
                .map(goal -> goalMapper.toSummary(goal, progressPercent(goal), remainingSeconds(goal)));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(readOnly = true)
    public Page<GoalSummaryDto> listForProfessor(UUID organizationId, String courseId, GoalStatus status,
                                                 Pageable pageable) {
        Page<GoalEntity> goals = status == null
                ? goalRepository.findByOrganizationIdAndCourseIdAndDeletedFalse(organizationId, courseId, pageable)
                : goalRepository.findByOrganizationIdAndCourseIdAndStatusAndDeletedFalse(
                        organizationId, courseId, status, pageable);
        return goals.map(goal -> goalMapper.toSummary(goal, progressPercent(goal), remainingSeconds(goal)));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(readOnly = true)
    public GoalStudentViewDto getForStudent(UUID organizationId, String courseId, Long goalId,
                                            String studentId) {
        GoalEntity goal = findGoal(organizationId, courseId, goalId);
        if (!STUDENT_VISIBLE_STATUSES.contains(goal.getStatus())) {
            throw notFound(courseId, goalId);
        }
        Optional<GoalContributionEntity> own =
                goalContributionRepository.findByOrganizationIdAndGoalIdAndStudentId(
                        organizationId, goal.getId(), studentId);
        return GoalStudentViewDto.builder()
                .goalId(goal.getId())
                .title(goal.getTitle())
                .description(goal.getDescription())
                .status(goal.getStatus())
                .benefitType(goal.getBenefitType())
                .rewardItem(goalMapper.toRewardItem(goal))
                .externalBenefit(goalMapper.toExternalBenefit(goal))
                .contributionMode(goal.getContributionMode())
                .minContribution(goal.getMinContribution())
                .maxPerStudent(goal.getMaxPerStudent())
                .fixedAmount(goal.getFixedAmount())
                .onFailure(goal.getOnFailure())
                .targetAmount(goal.getTargetAmount())
                .confirmedAmount(goal.getConfirmedAmount())
                .progressPercent(progressPercent(goal))
                .contributorsCount(goal.getContributorsCount())
                .closesAt(goal.getClosesAt())
                .remainingSeconds(remainingSeconds(goal))
                .myContribution(toMyContribution(goal, own.orElse(null)))
                .build();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(readOnly = true)
    public GoalProfessorViewDto getForProfessor(UUID organizationId, String courseId, Long goalId) {
        GoalEntity goal = findGoal(organizationId, courseId, goalId);
        // The professor and student views are separate wire contracts that share
        // most fields on purpose.
        // CPD-OFF
        return GoalProfessorViewDto.builder()
                .goalId(goal.getId())
                .title(goal.getTitle())
                .description(goal.getDescription())
                .status(goal.getStatus())
                .benefitType(goal.getBenefitType())
                .rewardItem(goalMapper.toRewardItem(goal))
                .externalBenefit(goalMapper.toExternalBenefit(goal))
                .contributionMode(goal.getContributionMode())
                .minContribution(goal.getMinContribution())
                .maxPerStudent(goal.getMaxPerStudent())
                .fixedAmount(goal.getFixedAmount())
                .onFailure(goal.getOnFailure())
                .targetAmount(goal.getTargetAmount())
                .confirmedAmount(goal.getConfirmedAmount())
                .progressPercent(progressPercent(goal))
                .contributorsCount(goal.getContributorsCount())
                .closesAt(goal.getClosesAt())
                .remainingSeconds(remainingSeconds(goal))
                .committedAmount(goal.getCommittedAmount())
                .publishedAt(goal.getPublishedAt())
                .hasContributions(amount(goal.getCommittedAmount()).signum() > 0)
                .build();
        // CPD-ON
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(readOnly = true)
    public GoalContributorsDto getContributors(UUID organizationId, String courseId, Long goalId) {
        GoalEntity goal = findGoal(organizationId, courseId, goalId);
        boolean showAmount = goal.getContributionMode() == GoalContributionMode.FREE;
        List<GoalContributionEntity> counted = confirmedContributions(organizationId, goal.getId());
        CohortStudentRoster roster = loadRoster(organizationId, courseId);
        List<CohortStudent> students = studentsOf(roster);
        Map<String, String> names = namesOf(students);
        List<GoalContributorDto> contributors = counted.stream()
                .map(row -> toContributor(row, names, showAmount))
                .toList();
        Set<String> contributorIds = counted.stream()
                .map(GoalContributionEntity::getStudentId)
                .collect(Collectors.toSet());
        List<GoalNonContributorDto> nonContributors = students.stream()
                .filter(student -> !contributorIds.contains(student.studentId()))
                .map(student -> new GoalNonContributorDto(student.studentId(), student.displayName()))
                .toList();
        return GoalContributorsDto.builder()
                .goalId(goal.getId())
                .contributionMode(goal.getContributionMode())
                .contributors(contributors)
                .nonContributors(nonContributors)
                .nonContributorsAvailable(roster.available())
                .build();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(readOnly = true)
    public GoalContributorsSummaryDto getContributorsSummary(UUID organizationId, String courseId, Long goalId,
                                                             String userId, boolean studentView) {
        GoalEntity goal = findGoal(organizationId, courseId, goalId);
        if (studentView && !STUDENT_VISIBLE_STATUSES.contains(goal.getStatus())) {
            throw notFound(courseId, goalId);
        }
        List<GoalContributionEntity> counted = confirmedContributions(organizationId, goal.getId());
        CohortStudentRoster roster = loadRoster(organizationId, courseId);
        Map<String, String> names = namesOf(studentsOf(roster));
        List<GoalContributorSummaryDto> contributors = counted.stream()
                .map(row -> GoalContributorSummaryDto.builder()
                        .displayName(names.get(row.getStudentId()))
                        .amount(row.getConfirmedAmount())
                        .isMe(row.getStudentId().equals(userId))
                        .contributedAt(row.getCreatedAt())
                        .build())
                .toList();
        return GoalContributorsSummaryDto.builder()
                .goalId(goal.getId())
                .contributors(contributors)
                .build();
    }

    /**
     * Reads the contributions that count as contributors: the statuses with
     * confirmed coins and an amount above zero, oldest first.
     *
     * @param organizationId organization the contributions belong to
     * @param goalId goal identifier
     * @return the counted contributions ordered by creation date
     */
    private List<GoalContributionEntity> confirmedContributions(UUID organizationId, Long goalId) {
        return goalContributionRepository.findByOrganizationIdAndGoalIdAndStatusIn(
                        organizationId, goalId, CONTRIBUTOR_STATUSES).stream()
                .filter(row -> amount(row.getConfirmedAmount()).signum() > 0)
                .sorted(Comparator.comparing(GoalContributionEntity::getCreatedAt,
                        Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
    }

    /**
     * Asks Cursos for the students of the course. A Cursos that does not answer,
     * or a null answer, is the same as a roster that is not available: the
     * contributors are still listed.
     *
     * @param organizationId organization of the course
     * @param courseId course cohort identifier
     * @return the roster, never {@code null}
     */
    private CohortStudentRoster loadRoster(UUID organizationId, String courseId) {
        try {
            CohortStudentRoster roster = courseCohortClient.listCohortStudents(organizationId, courseId);
            return roster == null ? CohortStudentRoster.unavailable() : roster;
        } catch (CourseServiceUnavailableException e) {
            LOGGER.warn("Cursos gave no student list for course {}; non contributors are not available",
                    courseId);
            return CohortStudentRoster.unavailable();
        }
    }

    /**
     * Returns the students of a roster, or an empty list when Cursos did not
     * give one.
     *
     * @param roster roster loaded from Cursos
     * @return the students, never {@code null}
     */
    private static List<CohortStudent> studentsOf(CohortStudentRoster roster) {
        return roster.available() && roster.students() != null ? roster.students() : List.of();
    }

    /**
     * Indexes the display names of the roster by student id.
     *
     * @param students students of the roster
     * @return the names by student id; a student without a name maps to
     *         {@code null}, the first entry wins on a repeated id
     */
    private static Map<String, String> namesOf(List<CohortStudent> students) {
        Map<String, String> names = new HashMap<>();
        for (CohortStudent student : students) {
            names.putIfAbsent(student.studentId(), student.displayName());
        }
        return names;
    }

    /**
     * Maps a contribution to its professor row.
     *
     * @param row the contribution
     * @param names display names by student id
     * @param showAmount whether the confirmed amount is part of the row
     * @return the contributor row; the amount is {@code null} when hidden
     */
    private static GoalContributorDto toContributor(GoalContributionEntity row, Map<String, String> names,
                                                    boolean showAmount) {
        return GoalContributorDto.builder()
                .studentId(row.getStudentId())
                .displayName(names.get(row.getStudentId()))
                .status(row.getStatus())
                .confirmedAmount(showAmount ? row.getConfirmedAmount() : null)
                .build();
    }

    private GoalEntity findGoal(UUID organizationId, String courseId, Long goalId) {
        return goalRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(organizationId, goalId, courseId)
                .orElseThrow(() -> notFound(courseId, goalId));
    }

    private static GoalNotFoundException notFound(String courseId, Long goalId) {
        return new GoalNotFoundException(
                String.format("La meta colectiva con id '%s' no existe en el curso '%s'.", goalId, courseId));
    }

    private GoalMyContributionDto toMyContribution(GoalEntity goal, GoalContributionEntity own) {
        return GoalMyContributionDto.builder()
                .confirmedAmount(own == null ? BigDecimal.ZERO : amount(own.getConfirmedAmount()))
                .pendingAmount(own == null ? BigDecimal.ZERO : amount(own.getPendingAmount()))
                .status(own == null ? null : own.getStatus())
                .remainingAllowance(remainingAllowance(goal, own))
                .lastRejectedIncrease(own == null ? null : toRejectedIncrease(own))
                .build();
    }

    private static GoalRejectedIncreaseDto toRejectedIncrease(GoalContributionEntity own) {
        if (own.getLastRejectedIncreaseAt() == null) {
            return null;
        }
        return GoalRejectedIncreaseDto.builder()
                .amount(own.getLastRejectedIncreaseAmount())
                .reason(own.getLastRejectedIncreaseReason())
                .rejectedAt(own.getLastRejectedIncreaseAt())
                .build();
    }

    /**
     * Progress over the confirmed amount, never the committed one: whole percent
     * rounded down and capped at 100.
     *
     * @param goal the goal entity
     * @return the progress percentage from 0 to 100
     */
    private static int progressPercent(GoalEntity goal) {
        BigDecimal target = amount(goal.getTargetAmount());
        if (target.signum() <= 0) {
            return 0;
        }
        int percent = amount(goal.getConfirmedAmount())
                .multiply(BigDecimal.valueOf(FULL_PROGRESS))
                .divide(target, 0, RoundingMode.DOWN)
                .intValue();
        return Math.min(percent, FULL_PROGRESS);
    }

    private long remainingSeconds(GoalEntity goal) {
        LocalDateTime closesAt = goal.getClosesAt();
        if (goal.getStatus() != GoalStatus.OPEN || closesAt == null) {
            return 0L;
        }
        return Math.max(0L, Duration.between(LocalDateTime.now(clock), closesAt).getSeconds());
    }

    private static BigDecimal remainingAllowance(GoalEntity goal, GoalContributionEntity own) {
        if (goal.getStatus() != GoalStatus.OPEN) {
            return BigDecimal.ZERO;
        }
        if (goal.getContributionMode() == GoalContributionMode.FIXED) {
            return fixedAllowance(goal, own);
        }
        return freeAllowance(goal, own);
    }

    /**
     * Same rule as the contribution calculator: a student who already put coins
     * in (confirmed plus pending) cannot contribute again, and the fixed amount
     * is capped by what is left of the goal.
     *
     * @param goal the goal entity
     * @param own the student's own contribution, or {@code null}
     * @return the coins the student can still contribute
     */
    private static BigDecimal fixedAllowance(GoalEntity goal, GoalContributionEntity own) {
        if (contributedBy(own).signum() > 0) {
            return BigDecimal.ZERO;
        }
        return amount(goal.getFixedAmount()).min(goalRemainder(goal));
    }

    private static BigDecimal freeAllowance(GoalEntity goal, GoalContributionEntity own) {
        BigDecimal goalRemainder = goalRemainder(goal);
        if (goal.getMaxPerStudent() == null) {
            return goalRemainder;
        }
        BigDecimal studentRemainder = nonNegative(goal.getMaxPerStudent().subtract(contributedBy(own)));
        return goalRemainder.min(studentRemainder);
    }

    private static BigDecimal goalRemainder(GoalEntity goal) {
        return nonNegative(amount(goal.getTargetAmount()).subtract(amount(goal.getCommittedAmount())));
    }

    private static BigDecimal contributedBy(GoalContributionEntity own) {
        if (own == null) {
            return BigDecimal.ZERO;
        }
        return amount(own.getConfirmedAmount()).add(amount(own.getPendingAmount()));
    }

    private static BigDecimal nonNegative(BigDecimal value) {
        return value.signum() < 0 ? BigDecimal.ZERO : value;
    }

    private static BigDecimal amount(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }
}
