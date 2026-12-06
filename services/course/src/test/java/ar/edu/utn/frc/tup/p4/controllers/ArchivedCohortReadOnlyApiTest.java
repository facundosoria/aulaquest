package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseActivity;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.entities.CourseSection;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.entities.QuizOption;
import ar.edu.utn.frc.tup.p4.entities.QuizQuestion;
import ar.edu.utn.frc.tup.p4.repositories.CourseActivityRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseSectionRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import ar.edu.utn.frc.tup.p4.repositories.StudentRosterRepository;
import ar.edu.utn.frc.tup.p4.services.kafka.KafkaEventPublisher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * CA6 de la US-06: una cohorte ARCHIVED no acepta modificaciones academicas
 * ordinarias, pero sus datos se siguen pudiendo leer.
 */
@SpringBootTest
@Transactional
class ArchivedCohortReadOnlyApiTest {

    private static final String API = "/api/course";

    private static final String READ_ONLY = "An archived Course Cohort is read-only";

    private static final UUID GESTOR_ID = UUID.randomUUID();

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private InstitutionRepository institutionRepository;

    @Autowired
    private CourseBaseRepository courseBaseRepository;

    @Autowired
    private CourseCohortRepository courseCohortRepository;

    @Autowired
    private CourseCohortProfessorRepository courseCohortProfessorRepository;

    @Autowired
    private CourseSectionRepository courseSectionRepository;

    @Autowired
    private CourseActivityRepository courseActivityRepository;

    @Autowired
    private EnrollmentRepository enrollmentRepository;

    @Autowired
    private StudentRosterRepository studentRosterRepository;

    @MockitoBean
    private KafkaEventPublisher eventPublisher;

    private CourseCohort cohort;

    private CourseSection section;

    private CourseActivity quiz;

    private QuizQuestion question;

    @BeforeEach
    void setUp() {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase courseBase = courseBaseRepository.save(TestOrganization.courseBase(institution, "Programacion IV", null));
        CourseCohort created = new CourseCohort(courseBase, LocalDate.of(2026, 4, 1), LocalDate.of(2026, 7, 31));
        created.setStatus(CohortStatus.ACTIVE);
        cohort = courseCohortRepository.save(created);
        courseCohortProfessorRepository.save(CourseCohortProfessor.builder()
                .courseCohort(cohort)
                .professorId(GESTOR_ID)
                .role(CohortProfessorRole.GESTOR)
                .active(true)
                .build());

        CourseSection newSection = new CourseSection(cohort, "Unidad 1", null, 0);
        newSection.setVisible(true);
        section = courseSectionRepository.save(newSection);

        QuizOption right = new QuizOption(UUID.randomUUID(), "4");
        QuizOption wrong = new QuizOption(UUID.randomUUID(), "5");
        question = new QuizQuestion(UUID.randomUUID(), "2+2?", List.of(right, wrong), right.id());
        CourseActivity activity = new CourseActivity(section, "Parcial", null, 0, List.of(question));
        activity.setVisible(true);
        quiz = courseActivityRepository.save(activity);

        cohort.setStatus(CohortStatus.ARCHIVED);
        courseCohortRepository.save(cohort);
    }

    @Test
    void sectionsCannotBeCreatedChangedReorderedOrRemoved() throws Exception {
        expectReadOnly(asGestor(post(API + "/course-cohorts/" + cohort.getId() + "/sections")
                .content("{\"title\":\"Unidad 2\"}")));
        expectReadOnly(asGestor(put(API + "/course-sections/" + section.getId())
                .content("{\"title\":\"Otra\",\"version\":0}")));
        expectReadOnly(asGestor(delete(API + "/course-sections/" + section.getId())));

        assertTrue(courseSectionRepository.findById(section.getId()).orElseThrow().isActive());
    }

    @Test
    void quizzesCannotBeCreatedChangedOrRemoved() throws Exception {
        expectReadOnly(asGestor(post(API + "/course-sections/" + section.getId() + "/activities")
                .content(quizBody("Nuevo"))));
        expectReadOnly(asGestor(put(API + "/course-activities/" + quiz.getId())
                .content("{\"title\":\"Renombrado\",\"is_blocking\":true}")));
        expectReadOnly(asGestor(patch(API + "/course-activities/" + quiz.getId() + "/deactivate")));

        CourseActivity stored = courseActivityRepository.findById(quiz.getId()).orElseThrow();
        assertEquals("Parcial", stored.getTitle());
        assertTrue(stored.isActive());
    }

    @Test
    void enrollmentsCannotBeWithdrawn() throws Exception {
        UUID studentId = UUID.randomUUID();
        Enrollment enrollment = enrollmentRepository.save(new Enrollment(
                cohort, studentId, Enrollment.TYPE_INVITATION_CODE, EnrollmentStatus.VALIDATED, studentId));

        expectReadOnly(asGestor(post(API + "/enrollments/" + enrollment.getId() + "/withdraw")
                .content("{\"reason\":\"Abandono\"}")));

        assertTrue(enrollmentRepository.findById(enrollment.getId()).orElseThrow().isActive());
    }

    @Test
    void theRosterCannotBeChanged() throws Exception {
        long before = studentRosterRepository.count();

        expectReadOnly(asGestor(post(API + "/course-cohorts/" + cohort.getId() + "/student-roster/entries")
                .content("{\"institutional_email\":\"usuario1@example.com\"}")));

        assertEquals(before, studentRosterRepository.count());
    }

    @Test
    void participantsCannotChangeGroupOrRole() throws Exception {
        String participant = API + "/course-cohorts/" + cohort.getId() + "/participants/" + UUID.randomUUID();

        expectReadOnly(asGestor(put(participant + "/group")
                .content("{\"cohort_group_id\":\"" + UUID.randomUUID() + "\"}")));
        expectReadOnly(asGestor(patch(participant + "/role")
                .content("{\"new_role\":\"PROFESSOR\"}")));
    }

    @Test
    void professorsCannotBeAssigned() throws Exception {
        expectReadOnly(asGestor(post(API + "/course-cohorts/" + cohort.getId() + "/professors")
                .content("{\"professor_id\":\"" + UUID.randomUUID() + "\",\"rol\":\"PROFESSOR\"}")));
    }

    @Test
    void itsAcademicDataCanStillBeRead() throws Exception {
        asGestor(get(API + "/course-cohorts/" + cohort.getId() + "/sections"))
                .andExpect(status().isOk());
        asGestor(get(API + "/course-activities/" + quiz.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title", is("Parcial")));
    }

    @Test
    void anActiveCohortStillAcceptsChanges() throws Exception {
        cohort.setStatus(CohortStatus.ACTIVE);
        courseCohortRepository.save(cohort);

        asGestor(post(API + "/course-cohorts/" + cohort.getId() + "/sections")
                .content("{\"title\":\"Unidad 2\"}"))
                .andExpect(status().isCreated());
    }

    private void expectReadOnly(ResultActions result) throws Exception {
        result.andExpect(status().isConflict())
                .andExpect(jsonPath("$.code", is("COURSE_COHORT_ARCHIVED")))
                .andExpect(jsonPath("$.message", is(READ_ONLY)));
    }

    private ResultActions asGestor(MockHttpServletRequestBuilder request) throws Exception {
        return as(GESTOR_ID, "GESTOR", request);
    }

    private ResultActions as(UUID userId, String role, MockHttpServletRequestBuilder request) throws Exception {
        MockMvc mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
        return mockMvc.perform(request
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Principal-Type", "user")
                .header("X-User-Id", userId.toString())
                .header("X-User-Roles", role));
    }

    private static String quizBody(String title) {
        return """
                {"title": "%s", "questions": [{"text": "1+1?", "options": [
                  {"text": "2", "is_correct": true}, {"text": "3", "is_correct": false}]}]}
                """.formatted(title);
    }
}
