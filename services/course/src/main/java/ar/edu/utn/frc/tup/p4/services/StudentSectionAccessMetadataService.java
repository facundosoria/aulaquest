package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.SectionAccessStateDto;
import ar.edu.utn.frc.tup.p4.dtos.SectionCompletionPrerequisiteDto;
import ar.edu.utn.frc.tup.p4.entities.ContentRestrictionCondition;
import ar.edu.utn.frc.tup.p4.entities.ContentRestrictionSet;
import ar.edu.utn.frc.tup.p4.entities.CourseSection;
import ar.edu.utn.frc.tup.p4.entities.RestrictionConditionType;
import ar.edu.utn.frc.tup.p4.repositories.ContentRestrictionSetRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.services.restrictions.SectionAccessDecision;
import ar.edu.utn.frc.tup.p4.services.restrictions.SectionRestrictionEvaluator;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Builds the minimal restriction metadata that a student may safely render. */
@Service
public class StudentSectionAccessMetadataService {

    /** Restriction configuration persistence. */
    private final ContentRestrictionSetRepository restrictions;
    /** Effective student access evaluator. */
    private final SectionRestrictionEvaluator evaluator;
    /** Authenticated user lookup. */
    private final CurrentUserProvider currentUserProvider;
    /** Course cohort role authorization. */
    private final SectionAccessPolicy accessPolicy;

    /**
     * @param restrictionRepository restriction configuration persistence
     * @param restrictionEvaluator effective student access evaluator
     * @param userProvider authenticated user lookup
     * @param sectionAccessPolicy course cohort role authorization
     */
    public StudentSectionAccessMetadataService(
            ContentRestrictionSetRepository restrictionRepository,
            SectionRestrictionEvaluator restrictionEvaluator,
            CurrentUserProvider userProvider,
            SectionAccessPolicy sectionAccessPolicy) {
        this.restrictions = restrictionRepository;
        this.evaluator = restrictionEvaluator;
        this.currentUserProvider = userProvider;
        this.accessPolicy = sectionAccessPolicy;
    }

    /**
     * Computes student-safe completion controls and lock explanations for a page.
     * @param sections sections returned on the current page
     * @param accessStates effective access states keyed by section identifier
     * @return completion controls and lock explanations keyed by section id
     */
    @Transactional(readOnly = true)
    public StudentSectionAccessMetadata forSections(
            Collection<CourseSection> sections,
            Map<UUID, SectionAccessStateDto> accessStates) {
        if (sections == null || sections.isEmpty()) {
            return StudentSectionAccessMetadata.empty();
        }
        CourseSection first = sections.iterator().next();
        UUID studentId = currentUserProvider.getUserId();
        UUID cohortId = first.getCourseCohort().getId();
        if (!accessPolicy.isStudentViewer(cohortId, studentId)) {
            return StudentSectionAccessMetadata.empty();
        }

        Map<UUID, Boolean> prerequisites = prerequisiteStates(
                restrictions.findByCourseSectionCourseCohortIdAndActiveTrue(cohortId), studentId);
        Map<UUID, List<SectionCompletionPrerequisiteDto>> blockedBy = new LinkedHashMap<>();
        for (CourseSection section : sections) {
            if (accessStates.getOrDefault(section.getId(), SectionAccessStateDto.AVAILABLE)
                    != SectionAccessStateDto.LOCKED) {
                continue;
            }
            List<SectionCompletionPrerequisiteDto> unmet = evaluator
                    .unmetVisibleCompletionPrerequisites(section, studentId).stream()
                    .map(this::toCompletionPrerequisite)
                    .toList();
            if (!unmet.isEmpty()) {
                blockedBy.put(section.getId(), unmet);
            }
        }
        return new StudentSectionAccessMetadata(prerequisites, blockedBy);
    }

    private SectionCompletionPrerequisiteDto toCompletionPrerequisite(CourseSection section) {
        return new SectionCompletionPrerequisiteDto()
                .sectionId(section.getId()).title(section.getTitle());
    }

    private Map<UUID, Boolean> prerequisiteStates(List<ContentRestrictionSet> sets,
                                                    UUID studentId) {
        Map<UUID, Boolean> result = new LinkedHashMap<>();
        for (ContentRestrictionSet set : sets) {
            CourseSection dependent = set.getCourseSection();
            if (dependent == null || !isEffectivelyVisible(dependent, studentId)) {
                continue;
            }
            for (ContentRestrictionCondition condition : set.getActiveConditions()) {
                if (condition.getType() == RestrictionConditionType.SECTION_COMPLETED
                        && condition.getRequiredSection() != null
                        && !dependent.getId().equals(condition.getRequiredSection().getId())
                        && isEffectivelyVisible(condition.getRequiredSection(), studentId)) {
                    result.put(condition.getRequiredSection().getId(), Boolean.TRUE);
                }
            }
        }
        return result;
    }

    private boolean isEffectivelyVisible(CourseSection section, UUID studentId) {
        if (!section.isActive() || !section.isVisible()) {
            return false;
        }
        SectionAccessDecision decision = evaluator.evaluateEffective(section, studentId);
        return decision.onUnmet() != ar.edu.utn.frc.tup.p4.entities.RestrictionOnUnmet.HIDDEN;
    }

    /**
     * Student-safe access metadata attached to the section listing.
     * @param completionPrerequisites flags keyed by prerequisite section id
     * @param blockedBy visible unmet prerequisites keyed by dependent section id
     */
    public record StudentSectionAccessMetadata(
            Map<UUID, Boolean> completionPrerequisites,
            Map<UUID, List<SectionCompletionPrerequisiteDto>> blockedBy) {

        /** @return empty metadata for non-student callers */
        public static StudentSectionAccessMetadata empty() {
            return new StudentSectionAccessMetadata(Map.of(), Map.of());
        }
    }
}
