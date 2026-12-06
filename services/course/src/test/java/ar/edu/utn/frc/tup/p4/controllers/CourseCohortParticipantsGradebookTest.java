package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.entities.CohortGroup;
import ar.edu.utn.frc.tup.p4.entities.CohortGroupMember;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.entities.StudentRoster;
import ar.edu.utn.frc.tup.p4.repositories.CohortGroupMemberRepository;
import ar.edu.utn.frc.tup.p4.repositories.CohortGroupRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentWithdrawalRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import ar.edu.utn.frc.tup.p4.repositories.StudentRosterRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Participants endpoint features used by the professor gradebook (issue #311).
 */
@SpringBootTest
@Transactional
class CourseCohortParticipantsGradebookTest {

    private static final String URL = "/api/course/course-cohorts/{courseCohortId}/participants";
    private static final UUID PROFESSOR_ID = UUID.fromString("2db91e4f-a408-4b4f-85ec-a68804984cad");

    @Autowired
    private WebApplicationContext webApplicationContext;
    @Autowired
    private CourseCohortRepository courseCohortRepository;
    @Autowired
    private CourseCohortProfessorRepository courseCohortProfessorRepository;
    @Autowired
    private EnrollmentRepository enrollmentRepository;
    @Autowired
    private EnrollmentWithdrawalRepository enrollmentWithdrawalRepository;
    @Autowired
    private StudentRosterRepository studentRosterRepository;
    @Autowired
    private CohortGroupRepository cohortGroupRepository;
    @Autowired
    private CohortGroupMemberRepository cohortGroupMemberRepository;
    @Autowired
    private CourseBaseRepository courseBaseRepository;
    @Autowired
    private InstitutionRepository institutionRepository;

    private MockMvc mockMvc;
    private CourseCohort cohort;

    @BeforeEach
    void setUp() {
        cohortGroupMemberRepository.deleteAll();
        cohortGroupRepository.deleteAll();
        enrollmentWithdrawalRepository.deleteAll();
        enrollmentRepository.deleteAll();
        studentRosterRepository.deleteAll();
        courseCohortProfessorRepository.deleteAll();
        courseCohortRepository.deleteAll();
        courseBaseRepository.deleteAll();
        institutionRepository.deleteAll();

        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .defaultRequest(post("/")
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", PROFESSOR_ID.toString())
                        .header("X-User-Roles", "GESTOR"))
                .build();

        Institution inst = institutionRepository.save(new Institution("UTN", true));
        CourseBase base = courseBaseRepository.save(TestOrganization.courseBase(inst, "Base", "Desc"));
        cohort = courseCohortRepository.save(
                new CourseCohort(base, LocalDate.now(), LocalDate.now().plusMonths(4)));
        courseCohortProfessorRepository.save(
                new CourseCohortProfessor(cohort, PROFESSOR_ID, CohortProfessorRole.PROFESSOR));
    }

    @Test
    void studentNumberIsReturnedAndNullWhenEnrollmentHasNone() throws Exception {
        student("Ana", "Lopez", "412084", EnrollmentStatus.VALIDATED);
        student("Bruno", "Martinez", null, EnrollmentStatus.VALIDATED);

        mockMvc.perform(get(URL, cohort.getId()).param("role", "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(2)))
                .andExpect(jsonPath("$.content[0].last_name", is("Lopez")))
                .andExpect(jsonPath("$.content[0].student_number", is("412084")))
                .andExpect(jsonPath("$.content[1].student_number", nullValue()));
    }

    @Test
    void fallsBackToTheRosterStudentNumberWhenEnrollmentHasNone() throws Exception {
        Enrollment enrollment = student("Ana", "Lopez", "412084", EnrollmentStatus.VALIDATED);
        enrollment.setStudentNumber(null);
        enrollmentRepository.save(enrollment);

        mockMvc.perform(get(URL, cohort.getId()).param("role", "STUDENT").param("search", "412084"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements", is(1)))
                .andExpect(jsonPath("$.content[0].student_number", is("412084")));
    }

    @Test
    void responseWithoutNewParametersKeepsItsShape() throws Exception {
        student("Ana", "Lopez", "1", EnrollmentStatus.VALIDATED);

        mockMvc.perform(get(URL, cohort.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements", is(2)))
                .andExpect(jsonPath("$.content[*].role", contains("STUDENT", "PROFESSOR")))
                .andExpect(jsonPath("$.focus").doesNotExist());
    }

    @Test
    void statusFilterAppliesBeforeCountingAndPaginating() throws Exception {
        student("Ana", "Alvarez", "1", EnrollmentStatus.VALIDATED);
        student("Beto", "Benitez", "2", EnrollmentStatus.PENDING);
        student("Carla", "Castro", "3", EnrollmentStatus.VALIDATED);
        student("Dario", "Diaz", "4", EnrollmentStatus.REJECTED);
        student("Elena", "Estevez", "5", EnrollmentStatus.VALIDATED);

        mockMvc.perform(get(URL, cohort.getId())
                        .param("role", "STUDENT").param("status", "VALIDATED")
                        .param("page", "0").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements", is(3)))
                .andExpect(jsonPath("$.total_pages", is(2)))
                .andExpect(jsonPath("$.content[*].last_name", contains("Alvarez", "Castro")));
    }

    @Test
    void unknownStatusAnswers400() throws Exception {
        mockMvc.perform(get(URL, cohort.getId()).param("status", "APPROVED"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void groupFilterCountsActiveMembershipsOfActiveGroupsOnce() throws Exception {
        CohortGroup groupA = group("Grupo A", true);
        CohortGroup groupB = group("Grupo B", true);
        CohortGroup inactiveGroup = group("Grupo viejo", false);
        Enrollment ana = student("Ana", "Alvarez", "1", EnrollmentStatus.VALIDATED);
        Enrollment beto = student("Beto", "Benitez", "2", EnrollmentStatus.VALIDATED);
        Enrollment carla = student("Carla", "Castro", "3", EnrollmentStatus.VALIDATED);
        Enrollment dario = student("Dario", "Diaz", "4", EnrollmentStatus.PENDING);
        member(groupA, ana, true);
        member(groupB, ana, true);
        member(groupA, beto, false);
        member(inactiveGroup, carla, true);
        member(groupA, dario, true);

        mockMvc.perform(get(URL, cohort.getId()).param("group_id", groupA.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements", is(2)))
                .andExpect(jsonPath("$.content[*].last_name", contains("Alvarez", "Diaz")))
                .andExpect(jsonPath("$.content[0].groups", hasSize(2)));

        mockMvc.perform(get(URL, cohort.getId())
                        .param("group_id", groupA.getId().toString()).param("status", "VALIDATED"))
                .andExpect(jsonPath("$.total_elements", is(1)))
                .andExpect(jsonPath("$.content[*].last_name", contains("Alvarez")));

        mockMvc.perform(get(URL, cohort.getId()).param("group_id", inactiveGroup.getId().toString()))
                .andExpect(jsonPath("$.total_elements", is(0)));
    }

    @Test
    void groupOfAnotherCohortReturnsEmptyPage() throws Exception {
        Enrollment ana = student("Ana", "Alvarez", "1", EnrollmentStatus.VALIDATED);
        CohortGroup own = group("Grupo A", true);
        member(own, ana, true);
        CourseCohort other = courseCohortRepository.save(
                new CourseCohort(cohort.getCourseBase(), LocalDate.now(), LocalDate.now().plusMonths(4)));
        CohortGroup foreign = new CohortGroup();
        foreign.setName("Ajeno");
        foreign.setCourseCohort(other);
        foreign.setActive(true);
        cohortGroupRepository.save(foreign);

        mockMvc.perform(get(URL, cohort.getId()).param("group_id", foreign.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", empty()))
                .andExpect(jsonPath("$.total_elements", is(0)));
    }

    @Test
    void searchIgnoresAccentsAndWordOrderAndFindsStudentNumber() throws Exception {
        student("Juan", "Pérez", "412084", EnrollmentStatus.VALIDATED);
        student("Juana", "Gomez", "300100", EnrollmentStatus.VALIDATED);

        for (String search : List.of("perez", "PÉREZ", "juan perez", "perez juan", "412084", "pere 4120")) {
            mockMvc.perform(get(URL, cohort.getId()).param("role", "STUDENT").param("search", search))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.total_elements", is(1)))
                    .andExpect(jsonPath("$.content[0].student_number", is("412084")));
        }
        mockMvc.perform(get(URL, cohort.getId()).param("role", "STUDENT").param("search", "juan"))
                .andExpect(jsonPath("$.total_elements", is(2)));
        mockMvc.perform(get(URL, cohort.getId()).param("role", "STUDENT").param("search", "100%"))
                .andExpect(jsonPath("$.total_elements", is(0)));
    }

    @Test
    void walkingAllPagesReturnsEachStudentOnceInTheSameOrder() throws Exception {
        CohortGroup groupA = group("Grupo A", true);
        CohortGroup groupB = group("Grupo B", true);
        List<String> expected = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            String lastName = "Apellido" + i;
            Enrollment enrollment = student("Nombre", lastName, String.valueOf(i), EnrollmentStatus.VALIDATED);
            member(groupA, enrollment, true);
            member(groupB, enrollment, true);
            expected.add(lastName);
        }

        List<String> seen = new ArrayList<>();
        for (int page = 0; page < 3; page++) {
            String body = mockMvc.perform(get(URL, cohort.getId())
                            .param("role", "STUDENT").param("group_id", groupA.getId().toString())
                            .param("page", String.valueOf(page)).param("size", "3"))
                    .andExpect(jsonPath("$.total_elements", is(7)))
                    .andExpect(jsonPath("$.total_pages", is(3)))
                    .andReturn().getResponse().getContentAsString();
            List<String> names = com.jayway.jsonpath.JsonPath.read(body, "$.content[*].last_name");
            seen.addAll(names);
        }
        assertEquals(expected, seen);
    }

    @Test
    void pageBeyondTheLastReturnsEmptyContentWithRealTotals() throws Exception {
        student("Ana", "Alvarez", "1", EnrollmentStatus.VALIDATED);
        student("Beto", "Benitez", "2", EnrollmentStatus.VALIDATED);

        mockMvc.perform(get(URL, cohort.getId()).param("role", "STUDENT").param("page", "5").param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", empty()))
                .andExpect(jsonPath("$.page", is(5)))
                .andExpect(jsonPath("$.total_elements", is(2)))
                .andExpect(jsonPath("$.total_pages", is(2)));
    }

    @Test
    void focusUserIdReturnsThePageThatContainsTheUserWithFilters() throws Exception {
        CohortGroup groupA = group("Grupo A", true);
        UUID target = null;
        for (int i = 0; i < 9; i++) {
            Enrollment enrollment = student("Nombre", "Apellido" + i, String.valueOf(i),
                    i % 3 == 0 ? EnrollmentStatus.PENDING : EnrollmentStatus.VALIDATED);
            member(groupA, enrollment, true);
            if (i == 7) {
                target = enrollment.getStudentId();
            }
        }
        // Validated in group A: Apellido1,2,4,5,7,8 -> Apellido7 is position 4: page 2, index 0.
        mockMvc.perform(get(URL, cohort.getId())
                        .param("role", "STUDENT").param("status", "VALIDATED")
                        .param("group_id", groupA.getId().toString())
                        .param("size", "2").param("page", "0")
                        .param("focus_user_id", target.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page", is(2)))
                .andExpect(jsonPath("$.total_elements", is(6)))
                .andExpect(jsonPath("$.total_pages", is(3)))
                .andExpect(jsonPath("$.content[*].last_name", contains("Apellido7", "Apellido8")))
                .andExpect(jsonPath("$.focus.found", is(true)))
                .andExpect(jsonPath("$.focus.page", is(2)))
                .andExpect(jsonPath("$.focus.index", is(0)));

        // Without the status filter the same user moves: position 7 -> page 3, index 1.
        mockMvc.perform(get(URL, cohort.getId())
                        .param("role", "STUDENT").param("size", "2")
                        .param("focus_user_id", target.toString()))
                .andExpect(jsonPath("$.page", is(3)))
                .andExpect(jsonPath("$.content[1].last_name", is("Apellido7")))
                .andExpect(jsonPath("$.focus.page", is(3)))
                .andExpect(jsonPath("$.focus.index", is(1)));
    }

    @Test
    void focusUserIdOutsideTheFilteredSetReturnsTheRequestedPage() throws Exception {
        Enrollment pending = student("Ana", "Alvarez", "1", EnrollmentStatus.PENDING);
        student("Beto", "Benitez", "2", EnrollmentStatus.VALIDATED);
        student("Carla", "Castro", "3", EnrollmentStatus.VALIDATED);

        mockMvc.perform(get(URL, cohort.getId())
                        .param("role", "STUDENT").param("status", "VALIDATED")
                        .param("size", "1").param("page", "1")
                        .param("focus_user_id", pending.getStudentId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page", is(1)))
                .andExpect(jsonPath("$.content[*].last_name", contains("Castro")))
                .andExpect(jsonPath("$.focus.found", is(false)))
                .andExpect(jsonPath("$.focus.page", nullValue()))
                .andExpect(jsonPath("$.focus.index", nullValue()))
                .andExpect(jsonPath("$.focus", org.hamcrest.Matchers.hasKey("page")))
                .andExpect(jsonPath("$.focus", org.hamcrest.Matchers.hasKey("index")));
    }

    private CohortGroup group(String name, boolean active) {
        CohortGroup group = new CohortGroup();
        group.setName(name);
        group.setCourseCohort(cohort);
        group.setActive(active);
        return cohortGroupRepository.save(group);
    }

    private void member(CohortGroup group, Enrollment enrollment, boolean active) {
        cohortGroupMemberRepository.save(CohortGroupMember.builder()
                .cohortGroup(group)
                .enrollment(enrollment)
                .active(active)
                .build());
    }

    private Enrollment student(String firstName, String lastName, String number, EnrollmentStatus status) {
        UUID studentId = UUID.randomUUID();
        studentRosterRepository.save(StudentRoster.builder()
                .courseCohort(cohort)
                .studentId(studentId)
                .studentNumber(number)
                .institutionalEmail(firstName.toLowerCase() + "." + lastName.toLowerCase() + "@frc.utn.edu.ar")
                .firstName(firstName)
                .lastName(lastName)
                .active(true)
                .build());
        return enrollmentRepository.save(Enrollment.builder()
                .courseCohort(cohort)
                .studentId(studentId)
                .studentNumber(number)
                .enrollmentType("ROSTER_MATCH")
                .status(status)
                .active(true)
                .build());
    }
}
