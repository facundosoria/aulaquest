package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.entities.CourseSection;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.entities.StudentSectionCompletion;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.repositories.StudentSectionCompletionRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.services.restrictions.SectionRestrictionEvaluator;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Student-owned manual completion marks for sections and subsections. */
@Service
public class StudentSectionCompletionService {

    /** Manual completion mark persistence. */
    private final StudentSectionCompletionRepository completions;
    /** Student enrollment persistence. */
    private final EnrollmentRepository enrollments;
    /** Cohort authorization policy. */
    private final SectionAccessPolicy accessPolicy;
    /** Effective section access evaluator. */
    private final SectionRestrictionEvaluator restrictionEvaluator;
    /** Authenticated user supplier. */
    private final CurrentUserProvider currentUserProvider;

    /**
     * Creates the completion workflow.
     * @param completionRepository manual completion persistence
     * @param enrollmentRepository enrollment persistence
     * @param sectionAccessPolicy cohort authorization policy
     * @param evaluator effective section access evaluator
     * @param userProvider authenticated user supplier
     */
    public StudentSectionCompletionService(StudentSectionCompletionRepository completionRepository,
                                           EnrollmentRepository enrollmentRepository,
                                           SectionAccessPolicy sectionAccessPolicy,
                                           SectionRestrictionEvaluator evaluator,
                                           CurrentUserProvider userProvider) {
        this.completions = completionRepository;
        this.enrollments = enrollmentRepository;
        this.accessPolicy = sectionAccessPolicy;
        this.restrictionEvaluator = evaluator;
        this.currentUserProvider = userProvider;
    }

    /**
     * Marks an effectively accessible section completed; repeated calls are no-ops.
     * @param section section or subsection to complete
     */
    @Transactional
    public void complete(CourseSection section) {
        UUID studentId = requireStudent(section);
        restrictionEvaluator.assertEffectivelyAccessible(section, studentId);
        Enrollment enrollment = requireValidatedEnrollment(section, studentId);
        StudentSectionCompletion mark = completions
                .findByCourseSectionIdAndEnrollmentId(section.getId(), enrollment.getId())
                .orElseGet(() -> new StudentSectionCompletion(section, enrollment, studentId));
        if (!mark.isActive()) {
            mark.complete(studentId);
        }
        completions.save(mark);
    }

    /**
     * Clears a student's own completion mark; repeated calls are idempotent.
     * @param section section or subsection whose completion is cleared
     */
    @Transactional
    public void clear(CourseSection section) {
        UUID studentId = requireStudent(section);
        Enrollment enrollment = requireValidatedEnrollment(section, studentId);
        completions.findByCourseSectionIdAndEnrollmentId(section.getId(), enrollment.getId())
                .filter(StudentSectionCompletion::isActive)
                .ifPresent(mark -> {
                    mark.clear(studentId);
                    completions.save(mark);
                });
    }

    /**
     * Returns current student's manual state for the supplied listed sections.
     * @param sections sections from the current cohort listing
     * @return completion state keyed by section identifier
     */
    @Transactional(readOnly = true)
    public Map<UUID, Boolean> completedStates(Collection<CourseSection> sections) {
        if (sections == null || sections.isEmpty()) {
            return Map.of();
        }
        CourseSection first = sections.iterator().next();
        UUID studentId = currentUserProvider.getUserId();
        if (!accessPolicy.isStudentViewer(first.getCourseCohort().getId(), studentId)) {
            return Map.of();
        }
        Enrollment enrollment = requireValidatedEnrollment(first, studentId);
        return completions.findByCourseSectionIdInAndEnrollmentIdAndActiveTrue(
                        sections.stream().map(CourseSection::getId).toList(), enrollment.getId())
                .stream().collect(Collectors.toMap(
                        mark -> mark.getCourseSection().getId(), ignored -> Boolean.TRUE,
                        (firstValue, ignored) -> firstValue));
    }

    private UUID requireStudent(CourseSection section) {
        UUID studentId = currentUserProvider.getUserId();
        if (!currentUserProvider.hasRole("STUDENT")
                || !accessPolicy.isStudentViewer(section.getCourseCohort().getId(), studentId)) {
            throw new CourseException(HttpStatus.FORBIDDEN, CourseErrorCodeDto.COURSE_ENROLLMENT_REQUIRED,
                    "Only an enrolled student can update section completion");
        }
        return studentId;
    }

    private Enrollment requireValidatedEnrollment(CourseSection section, UUID studentId) {
        return enrollments.findByCourseCohortIdAndStudentIdAndActiveTrue(
                        section.getCourseCohort().getId(), studentId)
                .filter(enrollment -> enrollment.getStatus() == EnrollmentStatus.VALIDATED)
                .orElseThrow(() -> new CourseException(HttpStatus.FORBIDDEN,
                        CourseErrorCodeDto.COURSE_ENROLLMENT_REQUIRED, "A validated enrollment is required"));
    }
}
