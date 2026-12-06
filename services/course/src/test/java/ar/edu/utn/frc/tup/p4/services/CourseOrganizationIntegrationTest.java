package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.dtos.CreateCourseBaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.CreateCourseCohortRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.CreateEnrollmentRequestDto;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.entities.CourseSection;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.events.UserEventPayloads.StudentRegistered;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseSectionRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;
import ar.edu.utn.frc.tup.p4.services.courseBase.CourseBaseService;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CourseCohortCreationService;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CourseCohortService;
import ar.edu.utn.frc.tup.p4.services.enrollment.EnrollmentEventPublisher;
import ar.edu.utn.frc.tup.p4.services.enrollment.EnrollmentService;
import ar.edu.utn.frc.tup.p4.services.enrollment.StudentRegistrationEnroller;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.data.domain.PageRequest;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

/** Exercises two organizations against the real JPA repositories. */
@SpringBootTest
@Transactional
class CourseOrganizationIntegrationTest {

    private static final UUID UBA_ID = UUID.fromString("00000000-0000-4000-8000-0000000000b2");

    @Autowired private InstitutionRepository institutions;
    @Autowired private CourseBaseRepository bases;
    @Autowired private CourseCohortRepository cohorts;
    @Autowired private CourseCohortProfessorRepository professors;
    @Autowired private EnrollmentRepository enrollments;
    @Autowired private CourseSectionRepository sections;
    @Autowired private CourseSectionService sectionService;
    @Autowired private CourseBaseService baseService;
    @Autowired private CourseCohortService cohortService;
    @Autowired private CourseCohortCreationService cohortCreation;
    @Autowired private EnrollmentService enrollmentService;
    @Autowired private StudentRegistrationEnroller registrationEnroller;

    @MockitoBean private CurrentUserProvider currentUser;
    @MockitoBean private EnrollmentEventPublisher enrollmentEvents;

    @AfterEach
    void clearRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void scopesReadsCreationAndInvitationEnrollment() {
        Institution institution = institutions.save(new Institution("Two tenant institution", true));
        CourseBase tup = bases.save(new CourseBase(institution, "TUP", "Course A", null,
                null, null, TestOrganization.ID));
        CourseBase uba = bases.save(new CourseBase(institution, "UBA", "Course B", null,
                null, null, UBA_ID));
        CourseCohort tupCohort = cohort(tup, "M10TUP01");
        CourseCohort ubaCohort = cohort(uba, "M10UBA01");
        UUID student = UUID.randomUUID();
        when(currentUser.getUserId()).thenReturn(student);
        professors.save(new CourseCohortProfessor(tupCohort, student, CohortProfessorRole.PROFESSOR));
        professors.save(new CourseCohortProfessor(ubaCohort, student, CohortProfessorRole.PROFESSOR));

        asUser(UBA_ID);
        assertEquals(1, professors.findByProfessorIdAndStatus(student, null,
                PageRequest.of(0, 10)).getTotalElements());
        assertNull(baseService.findById(tup.getId()));
        assertEquals(uba.getId(), baseService.getById(uba.getId()).getId());
        assertEquals(1, baseService.findAllByInstitutionId(institution.getId(), false).size());
        assertEquals(ubaCohort.getId(), cohortService.getCohortEntity(ubaCohort.getId()).getId());
        assertStatus(HttpStatus.NOT_FOUND, () -> cohortService.getCohortEntity(tupCohort.getId()));
        assertTrue(cohorts.findByIdAndActiveTrueForParameterUpdate(tupCohort.getId()).isEmpty());
        assertTrue(cohorts.findByInvitationCodeAndActiveTrue("M10TUP01").isEmpty());
        assertStatus(HttpStatus.NOT_FOUND, () -> enrollmentService.create(
                new CreateEnrollmentRequestDto().invitationCode("M10TUP01").studentNumber("A-1")));
        assertStatus(HttpStatus.NOT_FOUND, () -> cohortCreation.createCohort(
                new CreateCourseCohortRequestDto().courseBaseId(tup.getId())
                        .startDate(LocalDate.now().plusDays(1))
                        .endDate(LocalDate.now().plusDays(30)).professorId(student)));

        UUID createdId = baseService.create(new CreateCourseBaseRequestDto()
                .institutionId(institution.getId()).name("Course C")).getId();
        assertEquals(UBA_ID, bases.findById(createdId).orElseThrow().getOrganizationId());
        assertEquals(ubaCohort.getId(), enrollmentService.create(
                new CreateEnrollmentRequestDto().invitationCode("M10UBA01")
                        .studentNumber("B-1")).getCourseCohort().getId());
        assertEquals(1, enrollmentService.getMyActiveEnrollments().size());

        RequestContextHolder.resetRequestAttributes();
        OrganizationScope.withEventOrganization(TestOrganization.ID,
                () -> assertTrue(registrationEnroller.enroll(
                        new StudentRegistered(UUID.randomUUID(), "B-2", "M10UBA01", null)).isEmpty()));
        assertEquals(1, enrollments.findAllByStudentIdAndActiveTrue(student).size());
    }

    @Test
    void hidesTheSectionOfAnotherOrganization() {
        Institution institution = institutions.save(new Institution("Section tenant institution", true));
        CourseBase tup = bases.save(new CourseBase(institution, "TUP", "Course S", null,
                null, null, TestOrganization.ID));
        CourseCohort tupCohort = cohort(tup, "M10TUPS1");
        CourseSection section = sections.save(new CourseSection(tupCohort, "Unit 1", null, 0));
        UUID professor = UUID.randomUUID();
        when(currentUser.getUserId()).thenReturn(professor);
        professors.save(new CourseCohortProfessor(tupCohort, professor, CohortProfessorRole.PROFESSOR));

        asUser(UBA_ID);
        assertTrue(sections.findByIdAndActiveTrue(section.getId()).isEmpty());
        assertStatus(HttpStatus.NOT_FOUND, () -> sectionService.getById(section.getId()));

        asUser(TestOrganization.ID);
        assertEquals(section.getId(), sectionService.getById(section.getId()).getId());
    }

    private CourseCohort cohort(CourseBase base, String code) {
        CourseCohort cohort = new CourseCohort(base, LocalDate.now(), LocalDate.now().plusDays(30));
        cohort.setStatus(CohortStatus.ACTIVE);
        cohort.setInvitationCode(code);
        return cohorts.save(cohort);
    }

    private void asUser(UUID organizationId) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "user");
        request.addHeader(OrganizationScope.HEADER, organizationId.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    private void assertStatus(HttpStatus expected, Runnable action) {
        ResponseStatusException exception = assertThrows(ResponseStatusException.class, action::run);
        assertEquals(expected, exception.getStatusCode());
    }
}
