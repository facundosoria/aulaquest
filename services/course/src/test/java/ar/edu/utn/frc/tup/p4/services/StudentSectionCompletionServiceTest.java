package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseSection;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.entities.StudentSectionCompletion;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.repositories.StudentSectionCompletionRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.services.restrictions.SectionRestrictionEvaluator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StudentSectionCompletionServiceTest {

    @Mock
    private StudentSectionCompletionRepository completions;
    @Mock
    private EnrollmentRepository enrollments;
    @Mock
    private SectionAccessPolicy accessPolicy;
    @Mock
    private SectionRestrictionEvaluator restrictionEvaluator;
    @Mock
    private CurrentUserProvider currentUserProvider;

    private StudentSectionCompletionService service;

    private final UUID studentId = UUID.randomUUID();
    private final UUID cohortId = UUID.randomUUID();
    private final UUID sectionId = UUID.randomUUID();
    private CourseSection section;
    private Enrollment enrollment;

    @BeforeEach
    void setUp() {
        service = new StudentSectionCompletionService(
                completions, enrollments, accessPolicy, restrictionEvaluator, currentUserProvider);

        CourseCohort cohort = new CourseCohort();
        cohort.setId(cohortId);

        section = new CourseSection();
        section.setId(sectionId);
        section.setCourseCohort(cohort);

        enrollment = new Enrollment();
        enrollment.setId(UUID.randomUUID());
        enrollment.setStatus(EnrollmentStatus.VALIDATED);
        enrollment.setCourseCohort(cohort);
        enrollment.setStudentId(studentId);
    }

    @Test
    void completesNewMark() {
        when(currentUserProvider.getUserId()).thenReturn(studentId);
        when(currentUserProvider.hasRole("STUDENT")).thenReturn(true);
        when(accessPolicy.isStudentViewer(cohortId, studentId)).thenReturn(true);
        when(enrollments.findByCourseCohortIdAndStudentIdAndActiveTrue(cohortId, studentId))
                .thenReturn(Optional.of(enrollment));
        when(completions.findByCourseSectionIdAndEnrollmentId(sectionId, enrollment.getId()))
                .thenReturn(Optional.empty());

        service.complete(section);

        verify(restrictionEvaluator).assertEffectivelyAccessible(section, studentId);
        verify(completions).save(any(StudentSectionCompletion.class));
    }

    @Test
    void completesInactiveMark() {
        when(currentUserProvider.getUserId()).thenReturn(studentId);
        when(currentUserProvider.hasRole("STUDENT")).thenReturn(true);
        when(accessPolicy.isStudentViewer(cohortId, studentId)).thenReturn(true);
        when(enrollments.findByCourseCohortIdAndStudentIdAndActiveTrue(cohortId, studentId))
                .thenReturn(Optional.of(enrollment));

        StudentSectionCompletion existing = new StudentSectionCompletion(section, enrollment, studentId);
        existing.clear(studentId);
        assertThat(existing.isActive()).isFalse();

        when(completions.findByCourseSectionIdAndEnrollmentId(sectionId, enrollment.getId()))
                .thenReturn(Optional.of(existing));

        service.complete(section);

        assertThat(existing.isActive()).isTrue();
        verify(completions).save(existing);
    }

    @Test
    void rejectsCompletionWhenNotStudent() {
        when(currentUserProvider.getUserId()).thenReturn(studentId);
        when(currentUserProvider.hasRole("STUDENT")).thenReturn(false);

        assertThatThrownBy(() -> service.complete(section))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Only an enrolled student");

        verify(completions, never()).save(any());
    }

    @Test
    void rejectsCompletionWhenNotViewer() {
        when(currentUserProvider.getUserId()).thenReturn(studentId);
        when(currentUserProvider.hasRole("STUDENT")).thenReturn(true);
        when(accessPolicy.isStudentViewer(cohortId, studentId)).thenReturn(false);

        assertThatThrownBy(() -> service.complete(section))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Only an enrolled student");
    }

    @Test
    void rejectsCompletionWhenEnrollmentNotValidated() {
        when(currentUserProvider.getUserId()).thenReturn(studentId);
        when(currentUserProvider.hasRole("STUDENT")).thenReturn(true);
        when(accessPolicy.isStudentViewer(cohortId, studentId)).thenReturn(true);

        enrollment.setStatus(EnrollmentStatus.PENDING);
        when(enrollments.findByCourseCohortIdAndStudentIdAndActiveTrue(cohortId, studentId))
                .thenReturn(Optional.of(enrollment));

        assertThatThrownBy(() -> service.complete(section))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("A validated enrollment is required");
    }

    @Test
    void clearsActiveMark() {
        when(currentUserProvider.getUserId()).thenReturn(studentId);
        when(currentUserProvider.hasRole("STUDENT")).thenReturn(true);
        when(accessPolicy.isStudentViewer(cohortId, studentId)).thenReturn(true);
        when(enrollments.findByCourseCohortIdAndStudentIdAndActiveTrue(cohortId, studentId))
                .thenReturn(Optional.of(enrollment));

        StudentSectionCompletion existing = new StudentSectionCompletion(section, enrollment, studentId);
        when(completions.findByCourseSectionIdAndEnrollmentId(sectionId, enrollment.getId()))
                .thenReturn(Optional.of(existing));

        service.clear(section);

        assertThat(existing.isActive()).isFalse();
        verify(completions).save(existing);
    }

    @Test
    void clearDoesNothingWhenNoMarkFound() {
        when(currentUserProvider.getUserId()).thenReturn(studentId);
        when(currentUserProvider.hasRole("STUDENT")).thenReturn(true);
        when(accessPolicy.isStudentViewer(cohortId, studentId)).thenReturn(true);
        when(enrollments.findByCourseCohortIdAndStudentIdAndActiveTrue(cohortId, studentId))
                .thenReturn(Optional.of(enrollment));
        when(completions.findByCourseSectionIdAndEnrollmentId(sectionId, enrollment.getId()))
                .thenReturn(Optional.empty());

        service.clear(section);

        verify(completions, never()).save(any());
    }

    @Test
    void completedStatesReturnsEmptyWhenNullOrEmpty() {
        assertThat(service.completedStates(null)).isEmpty();
        assertThat(service.completedStates(List.of())).isEmpty();
    }

    @Test
    void completedStatesReturnsEmptyWhenNotStudentViewer() {
        when(currentUserProvider.getUserId()).thenReturn(studentId);
        when(accessPolicy.isStudentViewer(cohortId, studentId)).thenReturn(false);

        assertThat(service.completedStates(List.of(section))).isEmpty();
    }

    @Test
    void completedStatesReturnsCompletedMapForStudent() {
        when(currentUserProvider.getUserId()).thenReturn(studentId);
        when(accessPolicy.isStudentViewer(cohortId, studentId)).thenReturn(true);
        when(enrollments.findByCourseCohortIdAndStudentIdAndActiveTrue(cohortId, studentId))
                .thenReturn(Optional.of(enrollment));

        StudentSectionCompletion activeMark = new StudentSectionCompletion(section, enrollment, studentId);
        when(completions.findByCourseSectionIdInAndEnrollmentIdAndActiveTrue(List.of(sectionId), enrollment.getId()))
                .thenReturn(List.of(activeMark));

        Map<UUID, Boolean> result = service.completedStates(List.of(section));

        assertThat(result).containsEntry(sectionId, true);
    }
}
