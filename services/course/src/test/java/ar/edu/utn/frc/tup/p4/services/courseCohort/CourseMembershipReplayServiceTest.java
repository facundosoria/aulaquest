package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.ProfessorAssigned;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.StudentEnrolled;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.services.outbox.OutboxEventPublisher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.context.ApplicationEventPublisher;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CourseMembershipReplayServiceTest {

    private static final String ORGANIZATION_HEADER = "X-Organization-Id";

    @Mock
    private CourseCohortRepository cohorts;

    @Mock
    private CourseCohortProfessorRepository professors;

    @Mock
    private EnrollmentRepository enrollments;

    @Mock
    private ApplicationEventPublisher events;

    @Mock
    private OutboxEventPublisher outbox;

    @InjectMocks
    private CourseMembershipReplayService replayService;

    private CourseBase courseBase;
    private CourseCohort activeCohort;
    private UUID cohortId;

    @BeforeEach
    void setUp() {
        Institution institution = new Institution("UTN", true);
        courseBase = TestOrganization.courseBase(institution, "Algoritmos", "Algo", "Desc", UUID.randomUUID());
        cohortId = UUID.randomUUID();
        activeCohort = new CourseCohort(courseBase, LocalDate.now(), LocalDate.now().plusMonths(3));
        activeCohort.setId(cohortId);
        activeCohort.setStatus(CohortStatus.ACTIVE);
    }

    @Test
    void replaysActiveMembershipsWhenCohortsAndMembershipsExist() {
        when(cohorts.findAllByActiveTrueAndStatus(CohortStatus.ACTIVE)).thenReturn(List.of(activeCohort));

        CourseCohortProfessor prof1 = new CourseCohortProfessor(activeCohort, UUID.randomUUID(), CohortProfessorRole.PROFESSOR);
        prof1.setCreatedDatetime(LocalDateTime.now().minusDays(10));
        prof1.setCreatedUser(UUID.randomUUID());

        CourseCohortProfessor prof2 = new CourseCohortProfessor(activeCohort, UUID.randomUUID(), CohortProfessorRole.GESTOR);
        prof2.setCreatedDatetime(LocalDateTime.now().minusDays(5));

        when(professors.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(List.of(prof1, prof2));

        Enrollment enrollment1 = new Enrollment();
        enrollment1.setId(UUID.randomUUID());
        enrollment1.setCourseCohort(activeCohort);
        enrollment1.setStudentId(UUID.randomUUID());
        enrollment1.setStatus(EnrollmentStatus.VALIDATED);
        enrollment1.setEnrolledDatetime(LocalDateTime.now().minusDays(3));

        when(enrollments.findByCourseCohortIdAndStatusAndActiveTrue(cohortId, EnrollmentStatus.VALIDATED))
                .thenReturn(List.of(enrollment1));

        CourseMembershipReplayService.ReplayResult result = replayService.replayActiveMemberships();

        assertNotNull(result);
        assertEquals(2, result.professors());
        assertEquals(1, result.students());

        verify(outbox, times(3)).publish(any(), any());
    }

    @Test
    void replaysEmptyWhenNoActiveCohorts() {
        when(cohorts.findAllByActiveTrueAndStatus(CohortStatus.ACTIVE)).thenReturn(Collections.emptyList());

        CourseMembershipReplayService.ReplayResult result = replayService.replayActiveMemberships();

        assertNotNull(result);
        assertEquals(0, result.professors());
        assertEquals(0, result.students());

        verify(events, never()).publishEvent(any());
    }

    @Test
    void handlesNullCreatedDatetimeAndEnrolledDatetime() {
        when(cohorts.findAllByActiveTrueAndStatus(CohortStatus.ACTIVE)).thenReturn(List.of(activeCohort));

        CourseCohortProfessor prof = new CourseCohortProfessor(activeCohort, UUID.randomUUID(), CohortProfessorRole.PROFESSOR);
        prof.setCreatedDatetime(null);
        when(professors.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(List.of(prof));

        Enrollment enrollment = new Enrollment();
        enrollment.setId(UUID.randomUUID());
        enrollment.setCourseCohort(activeCohort);
        enrollment.setStudentId(UUID.randomUUID());
        enrollment.setEnrolledDatetime(null);
        when(enrollments.findByCourseCohortIdAndStatusAndActiveTrue(cohortId, EnrollmentStatus.VALIDATED))
                .thenReturn(List.of(enrollment));

        CourseMembershipReplayService.ReplayResult result = replayService.replayActiveMemberships();

        assertEquals(1, result.professors());
        assertEquals(1, result.students());

        verify(outbox, times(2)).publish(any(), any());
    }

    @Test
    void personReplayReadsOnlyActiveCohortsOwnedByTheCurrentOrganization() {
        UUID organizationId = UUID.randomUUID();
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(ORGANIZATION_HEADER, organizationId.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        when(cohorts.findAllByActiveTrueAndStatusAndCourseBaseOrganizationId(CohortStatus.ACTIVE, organizationId))
                .thenReturn(List.of(activeCohort));

        CourseMembershipReplayService.ReplayResult result = replayService.replayActiveMemberships();

        assertEquals(0, result.professors());
        assertEquals(0, result.students());
        verify(cohorts).findAllByActiveTrueAndStatusAndCourseBaseOrganizationId(CohortStatus.ACTIVE, organizationId);
        verify(cohorts, never()).findAllByActiveTrueAndStatus(CohortStatus.ACTIVE);
        RequestContextHolder.resetRequestAttributes();
    }
}
