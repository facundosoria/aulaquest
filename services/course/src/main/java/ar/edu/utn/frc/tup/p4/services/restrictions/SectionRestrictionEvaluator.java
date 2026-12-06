package ar.edu.utn.frc.tup.p4.services.restrictions;

import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import ar.edu.utn.frc.tup.p4.entities.ContentRestrictionCondition;
import ar.edu.utn.frc.tup.p4.entities.ContentRestrictionSet;
import ar.edu.utn.frc.tup.p4.entities.CourseSection;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.entities.RestrictionConditionType;
import ar.edu.utn.frc.tup.p4.entities.RestrictionOperator;
import ar.edu.utn.frc.tup.p4.repositories.CohortGroupMemberRepository;
import ar.edu.utn.frc.tup.p4.repositories.ContentRestrictionSetRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseActivityRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.repositories.StudentActivityCompletionRepository;
import ar.edu.utn.frc.tup.p4.repositories.StudentSectionCompletionRepository;
import org.springframework.stereotype.Component;
import org.springframework.http.HttpStatus;
import ar.edu.utn.frc.tup.p4.entities.RestrictionOnUnmet;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Optional;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Evaluates the configured DATE, GROUP and section-completion conditions. */
@Component
@SuppressWarnings({"PMD.GodClass", "PMD.CognitiveComplexity"})
public class SectionRestrictionEvaluator {

    /** Generic message that does not disclose hidden sections. */
    private static final String SECTION_NOT_FOUND = "Course Section not found";

    /**
     * Maximum number of parent levels walked while evaluating an ancestor
     * path. The domain allows one nesting level (root plus subsection), so
     * this cap sits far above any legitimate depth while still stopping a
     * corrupted cyclic parent chain from looping forever.
     */
    private static final int MAX_ANCESTOR_DEPTH = 10;

    /** Restriction configuration persistence. */
    private final ContentRestrictionSetRepository restrictionRepository;
    /** Validated student enrollment persistence. */
    private final EnrollmentRepository enrollmentRepository;
    /** Cohort group membership persistence. */
    private final CohortGroupMemberRepository groupMemberRepository;
    /** Activities used to calculate section completion. */
    private final CourseActivityRepository activityRepository;
    /** Per-enrollment activity completion persistence. */
    private final StudentActivityCompletionRepository completionRepository;
    /** Manual section completion persistence. */
    private final StudentSectionCompletionRepository sectionCompletionRepository;

    /**
     * @param restrictionRepo restriction configuration persistence
     * @param enrollmentRepo enrollment persistence
     * @param groupMemberRepo group membership persistence
     * @param activityRepo activity persistence
     * @param completionRepo activity completion persistence
     * @param sectionCompletionRepo manual section completion persistence
     */
    public SectionRestrictionEvaluator(ContentRestrictionSetRepository restrictionRepo,
                                       EnrollmentRepository enrollmentRepo,
                                       CohortGroupMemberRepository groupMemberRepo,
                                       CourseActivityRepository activityRepo,
                                       StudentActivityCompletionRepository completionRepo,
                                       StudentSectionCompletionRepository sectionCompletionRepo) {
        this.restrictionRepository = restrictionRepo;
        this.enrollmentRepository = enrollmentRepo;
        this.groupMemberRepository = groupMemberRepo;
        this.activityRepository = activityRepo;
        this.completionRepository = completionRepo;
        this.sectionCompletionRepository = sectionCompletionRepo;
    }

    /**
     * Evaluates access to a section for a validated student enrollment.
     * @param section section whose conditions are evaluated
     * @param studentId authenticated student identifier
     * @return access decision and presentation policy
     */
    public SectionAccessDecision evaluate(CourseSection section, UUID studentId) {
        Optional<Enrollment> enrollment = enrollmentRepository
                .findByCourseCohortIdAndStudentIdAndActiveTrue(
                        section.getCourseCohort().getId(), studentId)
                .filter(found -> found.getStatus() == EnrollmentStatus.VALIDATED);
        if (enrollment.isEmpty()) {
            return new SectionAccessDecision(false, null,
                    "A validated enrollment is required");
        }
        Optional<ContentRestrictionSet> configured = restrictionRepository
                .findByCourseSectionIdAndActiveTrue(section.getId());
        if (configured.isEmpty() || configured.get().getActiveConditions().isEmpty()) {
            return SectionAccessDecision.granted();
        }
        ContentRestrictionSet set = configured.get();
        EvaluationResult result = evaluateConditions(set, enrollment.get());
        if (result.allowed()) {
            return SectionAccessDecision.granted();
        }
        return new SectionAccessDecision(false, set.getOnUnmet(), unmetReason(result.unmet()));
    }

    /**
     * Rejects direct access according to the configured Moodle-style policy.
     * @param section section whose conditions are evaluated
     * @param studentId authenticated student identifier
     */
    public void assertAccessible(CourseSection section, UUID studentId) {
        SectionAccessDecision decision = evaluate(section, studentId);
        if (decision.allowed()) {
            return;
        }
        if (decision.onUnmet() == RestrictionOnUnmet.HIDDEN) {
            throw new CourseException(HttpStatus.NOT_FOUND, CourseErrorCodeDto.COURSE_SECTION_NOT_FOUND,
                    SECTION_NOT_FOUND);
        }
        throw new CourseException(HttpStatus.FORBIDDEN, CourseErrorCodeDto.COURSE_SECTION_LOCKED, decision.reason());
    }

    /**
     * Evaluates a section with every ancestor, so subsections inherit a restriction.
     * The walk is bounded so a cyclic parent chain evaluates each level once.
     *
     * @param section section or subsection requested by the student
     * @param studentId authenticated student identifier
     * @return the effective decision for the complete path
     */
    public SectionAccessDecision evaluateEffective(CourseSection section, UUID studentId) {
        SectionAccessDecision locked = null;
        Set<UUID> visited = new HashSet<>();
        CourseSection current = section;
        while (current != null
                && visited.size() < MAX_ANCESTOR_DEPTH
                && visited.add(current.getId())) {
            if (!current.isActive() || !current.isVisible()) {
                return new SectionAccessDecision(false, RestrictionOnUnmet.HIDDEN,
                        "The section is not available");
            }
            SectionAccessDecision decision = evaluate(current, studentId);
            if (!decision.allowed()) {
                if (decision.onUnmet() == RestrictionOnUnmet.HIDDEN) {
                    return decision;
                }
                if (locked == null) {
                    locked = decision;
                }
            }
            current = current.getParentSection();
        }
        return locked == null ? SectionAccessDecision.granted() : locked;
    }

    /**
     * Rejects direct access after evaluating the complete parent path.
     * @param section section or subsection requested by the student
     * @param studentId authenticated student identifier
     */
    public void assertEffectivelyAccessible(CourseSection section, UUID studentId) {
        SectionAccessDecision decision = evaluateEffective(section, studentId);
        if (decision.allowed()) {
            return;
        }
        if (decision.onUnmet() == RestrictionOnUnmet.HIDDEN) {
            throw new CourseException(HttpStatus.NOT_FOUND, CourseErrorCodeDto.COURSE_SECTION_NOT_FOUND,
                    SECTION_NOT_FOUND);
        }
        throw new CourseException(HttpStatus.FORBIDDEN, CourseErrorCodeDto.COURSE_SECTION_LOCKED, decision.reason());
    }

    /**
     * Returns visible unmet completion prerequisites for a section and its ancestors.
     * The parent walk is bounded by a visited set and a depth cap, so a
     * corrupted cyclic parent chain is evaluated once per level, not forever.
     * @param section section or subsection whose effective path is evaluated
     * @param studentId authenticated student identifier
     * @return visible unmet prerequisite sections without editorial rule details
     */
    public List<CourseSection> unmetVisibleCompletionPrerequisites(
            CourseSection section, UUID studentId) {
        Optional<Enrollment> enrollment = enrollmentRepository
                .findByCourseCohortIdAndStudentIdAndActiveTrue(
                        section.getCourseCohort().getId(), studentId)
                .filter(found -> found.getStatus() == EnrollmentStatus.VALIDATED);
        if (enrollment.isEmpty()) {
            return List.of();
        }
        Map<UUID, CourseSection> prerequisites = new LinkedHashMap<>();
        Set<UUID> visited = new HashSet<>();
        CourseSection current = section;
        while (current != null
                && visited.size() < MAX_ANCESTOR_DEPTH
                && visited.add(current.getId())) {
            restrictionRepository.findByCourseSectionIdAndActiveTrue(current.getId())
                    .ifPresent(set -> collectUnmetCompletionPrerequisites(
                            set, enrollment.get(), prerequisites));
            current = current.getParentSection();
        }
        return prerequisites.values().stream()
                .filter(required -> isEffectivelyVisible(required, studentId))
                .toList();
    }

    private void collectUnmetCompletionPrerequisites(ContentRestrictionSet set,
                                                      Enrollment enrollment,
                                                      Map<UUID, CourseSection> result) {
        EvaluationResult evaluation = evaluateConditions(set, enrollment);
        if (evaluation.allowed()) {
            return;
        }
        for (ContentRestrictionCondition condition : set.getActiveConditions()) {
            if (condition.getType() == RestrictionConditionType.SECTION_COMPLETED
                    && !isMet(condition, enrollment)
                    && condition.getRequiredSection() != null) {
                result.putIfAbsent(condition.getRequiredSection().getId(), condition.getRequiredSection());
            }
        }
    }

    private EvaluationResult evaluateConditions(ContentRestrictionSet set, Enrollment enrollment) {
        List<ContentRestrictionCondition> conditions = set.getActiveConditions();
        if (conditions.isEmpty()) {
            return new EvaluationResult(true, List.of());
        }
        List<ContentRestrictionCondition> groupConditions = new ArrayList<>();
        List<ContentRestrictionCondition> nonGroupConditions = new ArrayList<>();
        for (ContentRestrictionCondition condition : conditions) {
            if (condition.getType() == RestrictionConditionType.GROUP) {
                groupConditions.add(condition);
            } else {
                nonGroupConditions.add(condition);
            }
        }
        List<ContentRestrictionCondition> unmet = new ArrayList<>();
        int metCount = 0;
        for (ContentRestrictionCondition condition : nonGroupConditions) {
            if (isMet(condition, enrollment)) {
                metCount++;
            } else {
                unmet.add(condition);
            }
        }
        if (!groupConditions.isEmpty()) {
            if (isAnyGroupMet(groupConditions, enrollment)) {
                metCount++;
            } else {
                unmet.add(groupConditions.get(0));
            }
        }
        boolean allowed = set.getOperator() == RestrictionOperator.ALL
                ? unmet.isEmpty() : metCount > 0;
        return new EvaluationResult(allowed, unmet);
    }

    private boolean isAnyGroupMet(List<ContentRestrictionCondition> groupConditions, Enrollment enrollment) {
        for (ContentRestrictionCondition condition : groupConditions) {
            if (isMet(condition, enrollment)) {
                return true;
            }
        }
        return false;
    }

    private record EvaluationResult(boolean allowed, List<ContentRestrictionCondition> unmet) {
    }

    private boolean isEffectivelyVisible(CourseSection section, UUID studentId) {
        if (!section.isActive() || !section.isVisible()) {
            return false;
        }
        SectionAccessDecision decision = evaluateEffective(section, studentId);
        return decision.onUnmet() != RestrictionOnUnmet.HIDDEN;
    }

    private boolean isMet(ContentRestrictionCondition condition, Enrollment enrollment) {
        if (condition.getType() == RestrictionConditionType.DATE) {
            OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
            return (condition.getAvailableFrom() == null
                    || !now.isBefore(condition.getAvailableFrom()))
                    && (condition.getAvailableUntil() == null
                    || now.isBefore(condition.getAvailableUntil()));
        }
        if (condition.getType() == RestrictionConditionType.GROUP) {
            return groupMemberRepository.hasActiveMembershipInActiveGroup(
                    condition.getCohortGroup().getId(), enrollment.getId());
        }
        UUID requiredId = condition.getRequiredSection().getId();
        if (sectionCompletionRepository.existsByCourseSectionIdAndEnrollmentIdAndActiveTrue(
                requiredId, enrollment.getId())) {
            return true;
        }
        long total = activityRepository.countByCourseSectionIdAndActiveTrue(requiredId);
        return total > 0 && completionRepository
                .countCompletedActivities(requiredId, enrollment.getId()) == total;
    }

    private String unmetReason(List<ContentRestrictionCondition> conditions) {
        return conditions.stream()
                .filter(condition -> condition.getType() == RestrictionConditionType.SECTION_COMPLETED)
                .findFirst()
                .map(condition -> "Complete section '"
                        + condition.getRequiredSection().getTitle() + "' ("
                        + condition.getRequiredSection().getId() + ") first")
                .orElse("The section access restrictions are not met");
    }
}
