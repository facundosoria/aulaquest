package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.entities.CohortGroup;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.entities.StudentRoster;
import ar.edu.utn.frc.tup.p4.entities.InvitationStatus;
import ar.edu.utn.frc.tup.p4.repositories.CohortGroupMemberRepository;
import ar.edu.utn.frc.tup.p4.repositories.CohortGroupRepository;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentWithdrawal;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentWithdrawalRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import ar.edu.utn.frc.tup.p4.repositories.StudentRosterRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDate;
import java.util.UUID;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@Transactional
class CourseCohortParticipantsControllerTest {

    private static final String USER_ID = "2db91e4f-a408-4b4f-85ec-a68804984cad";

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

    @BeforeEach
    void setUp() {
        mockMvc = buildMockMvcForRole("GESTOR", UUID.fromString(USER_ID));
        cohortGroupMemberRepository.deleteAll();
        cohortGroupRepository.deleteAll();
        enrollmentWithdrawalRepository.deleteAll();
        enrollmentRepository.deleteAll();
        studentRosterRepository.deleteAll();
        courseCohortProfessorRepository.deleteAll();
        courseCohortRepository.deleteAll();
        courseBaseRepository.deleteAll();
        institutionRepository.deleteAll();
    }

    @AfterEach
    void tearDown() {
        cohortGroupMemberRepository.deleteAll();
        cohortGroupRepository.deleteAll();
        enrollmentWithdrawalRepository.deleteAll();
        enrollmentRepository.deleteAll();
        studentRosterRepository.deleteAll();
        courseCohortProfessorRepository.deleteAll();
        courseCohortRepository.deleteAll();
        courseBaseRepository.deleteAll();
        institutionRepository.deleteAll();
    }

    private CourseCohort seedCohort() {
        Institution inst = institutionRepository.save(new Institution("UTN", true));
        CourseBase base = courseBaseRepository.save(TestOrganization.courseBase(inst, "Base Course", "Desc"));
        return courseCohortRepository.save(
                new CourseCohort(base, LocalDate.now(), LocalDate.now().plusMonths(4)));
    }

    private MockMvc buildMockMvcForRole(String role, UUID userId) {
        return MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .defaultRequest(post("/")
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", userId.toString())
                        .header("X-User-Roles", role))
                .build();
    }

    @Test
    void escenario1_profesorVisualizaNominaDeParticipantesExitosamente() throws Exception {
        CourseCohort cohort = seedCohort();
        UUID professorId = UUID.fromString(USER_ID);
        UUID studentId = UUID.randomUUID();

        // Docente asignado
        courseCohortProfessorRepository.save(
                new CourseCohortProfessor(cohort, professorId, CohortProfessorRole.PROFESSOR));

        // Alumno con padron y matricula
        studentRosterRepository.save(StudentRoster.builder()
                .courseCohort(cohort)
                .studentId(studentId)
                .studentNumber("legajo-101")
                .institutionalEmail("usuario142@example.com")
                .firstName("Ana")
                .lastName("Lopez")
                .active(true)
                .build());

        enrollmentRepository.save(Enrollment.builder()
                .courseCohort(cohort)
                .studentId(studentId)
                .studentNumber("legajo-101")
                .enrollmentType("ROSTER_MATCH")
                .status(EnrollmentStatus.VALIDATED)
                .active(true)
                .build());

        // GET /api/course/course-cohorts/{courseCohortId}/participants responde 200 con total
        mockMvc.perform(get("/api/course/course-cohorts/{courseCohortId}/participants", cohort.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total", is(2)))
                .andExpect(jsonPath("$.total_elements", is(2)))
                .andExpect(jsonPath("$.content", hasSize(2)))
                .andExpect(jsonPath("$.page", is(0)))
                .andExpect(jsonPath("$.page_size", is(20)));
    }

    @Test
    void escenario2_filtradoDinamicoDeParticipantesPorRol() throws Exception {
        CourseCohort cohort = seedCohort();
        UUID professorId = UUID.fromString(USER_ID);
        UUID studentId = UUID.randomUUID();

        courseCohortProfessorRepository.save(
                new CourseCohortProfessor(cohort, professorId, CohortProfessorRole.PROFESSOR));

        studentRosterRepository.save(StudentRoster.builder()
                .courseCohort(cohort)
                .studentId(studentId)
                .studentNumber("legajo-202")
                .institutionalEmail("usuario143@example.com")
                .firstName("Martin")
                .lastName("Gomez")
                .active(true)
                .build());

        enrollmentRepository.save(Enrollment.builder()
                .courseCohort(cohort)
                .studentId(studentId)
                .studentNumber("legajo-202")
                .enrollmentType("ROSTER_MATCH")
                .status(EnrollmentStatus.VALIDATED)
                .active(true)
                .build());

        // Filtro por rol Estudiante (no debe exponer studentNumber)
        mockMvc.perform(get("/api/course/course-cohorts/{courseCohortId}/participants", cohort.getId())
                        .param("role", "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total", is(1)))
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].first_name", is("Martin")))
                .andExpect(jsonPath("$.content[0].last_name", is("Gomez")))
                .andExpect(jsonPath("$.content[0].full_name", is("Martin Gomez")))
                .andExpect(jsonPath("$.content[0].email", is("usuario143@example.com")))
                .andExpect(jsonPath("$.content[0].role", is("STUDENT")));

        // Filtro por rol Docente
        mockMvc.perform(get("/api/course/course-cohorts/{courseCohortId}/participants", cohort.getId())
                        .param("role", "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total", is(1)))
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].role", is("PROFESSOR")));
    }

    @Test
    void escenario3_manejoDeCohorteSinParticipantesMatriculados() throws Exception {
        CourseCohort cohort = seedCohort();

        mockMvc.perform(get("/api/course/course-cohorts/{courseCohortId}/participants", cohort.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total", is(0)))
                .andExpect(jsonPath("$.total_elements", is(0)))
                .andExpect(jsonPath("$.content", hasSize(0)));
    }

    @Test
    void retorna404CuandoCohorteNoExiste() throws Exception {
        mockMvc.perform(get("/api/course/course-cohorts/{courseCohortId}/participants", UUID.randomUUID()))
                .andExpect(status().isNotFound());
    }

    @Test
    void deniegaAcceso403ParaEstudiantes() throws Exception {
        CourseCohort cohort = seedCohort();
        UUID studentId = UUID.randomUUID();

        MockMvc studentMockMvc = buildMockMvcForRole("STUDENT", studentId);

        studentMockMvc.perform(get("/api/course/course-cohorts/{courseCohortId}/participants", cohort.getId()))
                .andExpect(status().isForbidden());
    }

    @Test
    void changeParticipantRole_selfModificationForbidden_returns400() throws Exception {
        CourseCohort cohort = seedCohort();
        UUID gestorId = UUID.fromString(USER_ID);

        // Gestor assigned in cohort
        CourseCohortProfessor gestorProf = courseCohortProfessorRepository.save(
                new CourseCohortProfessor(cohort, gestorId, CohortProfessorRole.GESTOR));

        String requestJson = """
                {
                    "new_role": "PROFESSOR"
                }
                """;

        mockMvc.perform(patch("/api/course/course-cohorts/{cohortId}/participants/{participantId}/role",
                        cohort.getId(), gestorProf.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestJson))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", is("Users cannot modify their own role")));
    }

    @Test
    void changeParticipantRole_successForOtherUser() throws Exception {
        CourseCohort cohort = seedCohort();
        UUID otherStudentId = UUID.randomUUID();

        Enrollment enrollment = enrollmentRepository.save(Enrollment.builder()
                .courseCohort(cohort)
                .studentId(otherStudentId)
                .enrollmentType("ROSTER_MATCH")
                .status(EnrollmentStatus.VALIDATED)
                .active(true)
                .build());

        String requestJson = """
                {
                    "new_role": "PROFESSOR"
                }
                """;

        mockMvc.perform(patch("/api/course/course-cohorts/{cohortId}/participants/{participantId}/role",
                        cohort.getId(), enrollment.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role", is("PROFESSOR")))
                .andExpect(jsonPath("$.user_id", is(otherStudentId.toString())));
    }

    @Test
    void assignParticipantGroup_success() throws Exception {
        CourseCohort cohort = seedCohort();
        UUID studentId = UUID.randomUUID();

        Enrollment enrollment = enrollmentRepository.save(Enrollment.builder()
                .courseCohort(cohort)
                .studentId(studentId)
                .enrollmentType("ROSTER_MATCH")
                .status(EnrollmentStatus.VALIDATED)
                .active(true)
                .build());

        CohortGroup group = new CohortGroup();
        group.setName("Comision 2");
        group.setCourseCohort(cohort);
        group.setActive(true);
        cohortGroupRepository.save(group);

        String requestJson = String.format("""
                {
                    "cohort_group_id": "%s"
                }
                """, group.getId());

        mockMvc.perform(put("/api/course/course-cohorts/{cohortId}/participants/{participantId}/group",
                        cohort.getId(), enrollment.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.group_id", is(group.getId().toString())))
                .andExpect(jsonPath("$.group_name", is("Comision 2")));
    }

    @Test
    void assignParticipantGroup_preservesOtherMembershipsAndIsIdempotent() throws Exception {
        CourseCohort cohort = seedCohort();
        UUID studentId = UUID.randomUUID();

        Enrollment enrollment = enrollmentRepository.save(Enrollment.builder()
                .courseCohort(cohort)
                .studentId(studentId)
                .enrollmentType("ROSTER_MATCH")
                .status(EnrollmentStatus.VALIDATED)
                .active(true)
                .build());

        CohortGroup group1 = new CohortGroup();
        group1.setName("Grupo 1");
        group1.setCourseCohort(cohort);
        group1.setActive(true);
        cohortGroupRepository.save(group1);

        CohortGroup group2 = new CohortGroup();
        group2.setName("Grupo 2");
        group2.setCourseCohort(cohort);
        group2.setActive(true);
        cohortGroupRepository.save(group2);

        String jsonG1 = String.format("{\"cohort_group_id\": \"%s\"}", group1.getId());
        String jsonG2 = String.format("{\"cohort_group_id\": \"%s\"}", group2.getId());

        // 1. Assign G1
        mockMvc.perform(put("/api/course/course-cohorts/{cohortId}/participants/{participantId}/group",
                        cohort.getId(), enrollment.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonG1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.group_id", is(group1.getId().toString())));

        // 2. Add G2 without removing G1
        mockMvc.perform(put("/api/course/course-cohorts/{cohortId}/participants/{participantId}/group",
                        cohort.getId(), enrollment.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonG2))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.groups", org.hamcrest.Matchers.hasSize(2)))
                .andExpect(jsonPath("$.groups[*].id", org.hamcrest.Matchers.containsInAnyOrder(
                        group1.getId().toString(), group2.getId().toString())))
                .andExpect(jsonPath("$.group_id").doesNotExist());

        // 3. Reassign G2 (idempotent PUT test)
        mockMvc.perform(put("/api/course/course-cohorts/{cohortId}/participants/{participantId}/group",
                        cohort.getId(), enrollment.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonG2))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.groups", org.hamcrest.Matchers.hasSize(2)))
                .andExpect(jsonPath("$.groups[*].id", org.hamcrest.Matchers.containsInAnyOrder(
                        group1.getId().toString(), group2.getId().toString())))
                .andExpect(jsonPath("$.group_id").doesNotExist());

        assertEquals(2, cohortGroupMemberRepository.findAllByEnrollmentIdAndActiveTrue(enrollment.getId()).size());
    }

    @Test
    void assignParticipantGroup_failsWhenEnrollmentPending() throws Exception {
        CourseCohort cohort = seedCohort();
        UUID studentId = UUID.randomUUID();

        Enrollment enrollment = enrollmentRepository.save(Enrollment.builder()
                .courseCohort(cohort)
                .studentId(studentId)
                .enrollmentType("INVITATION_CODE")
                .status(EnrollmentStatus.PENDING)
                .active(true)
                .build());

        CohortGroup group = new CohortGroup();
        group.setName("Grupo 1");
        group.setCourseCohort(cohort);
        group.setActive(true);
        cohortGroupRepository.save(group);

        String json = String.format("{\"cohort_group_id\": \"%s\"}", group.getId());

        mockMvc.perform(put("/api/course/course-cohorts/{cohortId}/participants/{participantId}/group",
                        cohort.getId(), enrollment.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andExpect(status().isBadRequest());
    }

    @Test
    void permiteAcceso200ParaAdminSinRolGestor() throws Exception {
        CourseCohort cohort = seedCohort();
        MockMvc adminMockMvc = buildMockMvcForRole("ADMIN", UUID.randomUUID());

        adminMockMvc.perform(get("/api/course/course-cohorts/{courseCohortId}/participants", cohort.getId()))
                .andExpect(status().isOk());
    }

    @Test
    void participanteInvitadoSinMatriculaApareceComoPendingConRequestSentDatetime() throws Exception {
        CourseCohort cohort = seedCohort();
        UUID professorId = UUID.fromString(USER_ID);

        courseCohortProfessorRepository.save(
                new CourseCohortProfessor(cohort, professorId, CohortProfessorRole.PROFESSOR));

        studentRosterRepository.save(StudentRoster.builder()
                .courseCohort(cohort)
                .studentId(null)
                .studentNumber("legajo-999")
                .institutionalEmail("usuario144@example.com")
                .firstName("Carlos")
                .lastName("Perez")
                .invitationStatus(InvitationStatus.SENT)
                .active(true)
                .build());

        mockMvc.perform(get("/api/course/course-cohorts/{courseCohortId}/participants", cohort.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total", is(2)))
                .andExpect(jsonPath("$.content[?(@.email=='usuario144@example.com')].status", hasItem("PENDING")))
                .andExpect(jsonPath("$.content[?(@.email=='usuario144@example.com')].role", hasItem("STUDENT")))
                .andExpect(jsonPath("$.content[?(@.email=='usuario144@example.com')].request_sent_datetime", notNullValue()));
    }

    @Test
    void syncCourseCohortParticipantGroups_success() throws Exception {
        CourseCohort cohort = seedCohort();
        UUID studentId = UUID.randomUUID();

        Enrollment enrollment = enrollmentRepository.save(Enrollment.builder()
                .courseCohort(cohort)
                .studentId(studentId)
                .enrollmentType("ROSTER_MATCH")
                .status(EnrollmentStatus.VALIDATED)
                .active(true)
                .build());

        CohortGroup g1 = new CohortGroup();
        g1.setName("Grupo Alfa");
        g1.setCourseCohort(cohort);
        g1.setActive(true);
        cohortGroupRepository.save(g1);

        CohortGroup g2 = new CohortGroup();
        g2.setName("Grupo Beta");
        g2.setCourseCohort(cohort);
        g2.setActive(true);
        cohortGroupRepository.save(g2);

        String json = String.format("{\"cohort_group_ids\": [\"%s\", \"%s\"]}", g1.getId(), g2.getId());

        mockMvc.perform(put("/api/course/course-cohorts/{cohortId}/participants/{participantId}/groups",
                        cohort.getId(), enrollment.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.groups", hasSize(2)))
                .andExpect(jsonPath("$.groups[?(@.name=='Grupo Alfa')]", notNullValue()))
                .andExpect(jsonPath("$.groups[?(@.name=='Grupo Beta')]", notNullValue()));

        assertEquals(2, cohortGroupMemberRepository.findAllByEnrollmentIdAndActiveTrue(enrollment.getId()).size());
    }

    @Test
    void updateCourseCohortProfessor_withdrawByGestor_appearsWithdrawnInParticipants() throws Exception {
        CourseCohort cohort = seedCohort();
        UUID prof1Id = UUID.fromString(USER_ID);
        UUID prof2Id = UUID.randomUUID();

        courseCohortProfessorRepository.save(
                new CourseCohortProfessor(cohort, prof1Id, CohortProfessorRole.PROFESSOR));
        CourseCohortProfessor prof2 = courseCohortProfessorRepository.save(
                new CourseCohortProfessor(cohort, prof2Id, CohortProfessorRole.PROFESSOR));

        String patchJson = "{\"active\": false, \"reason\": \"Baja del docente\"}";

        mockMvc.perform(patch("/api/course/course-cohorts/{cohortId}/professors/{professorId}",
                        cohort.getId(), prof2.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(patchJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("WITHDRAWN")));

        mockMvc.perform(get("/api/course/course-cohorts/{courseCohortId}/participants", cohort.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total", is(2)))
                .andExpect(jsonPath("$.content[?(@.user_id=='" + prof2Id + "')].status", hasItem("WITHDRAWN")))
                .andExpect(jsonPath("$.content[?(@.user_id=='" + prof1Id + "')].status", hasItem("ACTIVE")));
    }

    @Test
    void participanteEstudianteDadoDeBajaApareceComoWithdrawnEnParticipants() throws Exception {
        CourseCohort cohort = seedCohort();
        UUID profId = UUID.fromString(USER_ID);
        UUID studentId = UUID.randomUUID();

        courseCohortProfessorRepository.save(
                new CourseCohortProfessor(cohort, profId, CohortProfessorRole.PROFESSOR));

        studentRosterRepository.save(StudentRoster.builder()
                .courseCohort(cohort)
                .studentId(studentId)
                .studentNumber("legajo-baja")
                .institutionalEmail("usuario145@example.com")
                .firstName("Laura")
                .lastName("Gomez")
                .active(true)
                .build());

        Enrollment enrollment = enrollmentRepository.save(Enrollment.builder()
                .courseCohort(cohort)
                .studentId(studentId)
                .studentNumber("legajo-baja")
                .enrollmentType("ROSTER_MATCH")
                .status(EnrollmentStatus.VALIDATED)
                .active(false)
                .build());

        enrollmentWithdrawalRepository.save(new EnrollmentWithdrawal(enrollment, "Renuncia", profId));

        mockMvc.perform(get("/api/course/course-cohorts/{courseCohortId}/participants", cohort.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total", is(2)))
                .andExpect(jsonPath("$.content[?(@.email=='usuario145@example.com')].status", hasItem("WITHDRAWN")))
                .andExpect(jsonPath("$.content[?(@.email=='usuario145@example.com')].role", hasItem("STUDENT")));
    }

    @Test
    void updateCourseCohortProfessor_hierarchyAndRules() throws Exception {
        CourseCohort cohort = seedCohort();
        UUID titular1Id = UUID.randomUUID();
        UUID titular2Id = UUID.randomUUID();
        UUID readOnlyId = UUID.randomUUID();

        CourseCohortProfessor pTitular1 = courseCohortProfessorRepository.save(
                new CourseCohortProfessor(cohort, titular1Id, CohortProfessorRole.PROFESSOR));
        CourseCohortProfessor pTitular2 = courseCohortProfessorRepository.save(
                new CourseCohortProfessor(cohort, titular2Id, CohortProfessorRole.PROFESSOR));
        CourseCohortProfessor pReadOnly = courseCohortProfessorRepository.save(
                new CourseCohortProfessor(cohort, readOnlyId, CohortProfessorRole.PROFESSOR_READ_ONLY));
        CourseCohortProfessor pGestor = courseCohortProfessorRepository.save(
                new CourseCohortProfessor(cohort, UUID.randomUUID(), CohortProfessorRole.GESTOR));

        MockMvc profMockMvc = buildMockMvcForRole("PROFESSOR", titular1Id);

        // 1. Titular tries to withdraw themselves -> 400
        profMockMvc.perform(patch("/api/course/course-cohorts/{cohortId}/professors/{professorId}",
                        cohort.getId(), pTitular1.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"active\": false}"))
                .andExpect(status().isBadRequest());

        // 2. Titular tries to withdraw gestor -> 403 Forbidden
        profMockMvc.perform(patch("/api/course/course-cohorts/{cohortId}/professors/{professorId}",
                        cohort.getId(), pGestor.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"active\": false}"))
                .andExpect(status().isForbidden());

        // 3. Titular withdraws read-only professor -> 200
        profMockMvc.perform(patch("/api/course/course-cohorts/{cohortId}/professors/{professorId}",
                        cohort.getId(), pReadOnly.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"active\": false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("WITHDRAWN")));

        // 4. Titular withdraws another titular -> 200 OK (count of responsible remains >= 1)
        profMockMvc.perform(patch("/api/course/course-cohorts/{cohortId}/professors/{professorId}",
                        cohort.getId(), pTitular2.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"active\": false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("WITHDRAWN")));

        // Withdraw gestor as Gestor -> OK
        mockMvc.perform(patch("/api/course/course-cohorts/{cohortId}/professors/{professorId}",
                        cohort.getId(), pGestor.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"active\": false}"))
                .andExpect(status().isOk());

        // Now titular1 is the last active responsible. Trying to withdraw titular1 -> 409 Conflict
        mockMvc.perform(patch("/api/course/course-cohorts/{cohortId}/professors/{professorId}",
                        cohort.getId(), pTitular1.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"active\": false}"))
                .andExpect(status().isConflict());
    }

    @Test
    void updateCourseCohortProfessor_reactivationHierarchyAndRules() throws Exception {
        CourseCohort cohort = seedCohort();
        UUID titular1Id = UUID.randomUUID();
        UUID titular2Id = UUID.randomUUID();
        UUID readOnlyId = UUID.randomUUID();
        UUID externalProfId = UUID.randomUUID();
        UUID gestorUserId = UUID.randomUUID();

        courseCohortProfessorRepository.save(
                new CourseCohortProfessor(cohort, titular1Id, CohortProfessorRole.PROFESSOR));
        CourseCohortProfessor pTitular2 = courseCohortProfessorRepository.save(
                new CourseCohortProfessor(cohort, titular2Id, CohortProfessorRole.PROFESSOR));
        CourseCohortProfessor pReadOnly = courseCohortProfessorRepository.save(
                new CourseCohortProfessor(cohort, readOnlyId, CohortProfessorRole.PROFESSOR_READ_ONLY));
        CourseCohortProfessor pGestor = courseCohortProfessorRepository.save(
                new CourseCohortProfessor(cohort, gestorUserId, CohortProfessorRole.GESTOR));

        // Withdraw pTitular2, pReadOnly and pGestor as Gestor so they can be reactivated
        mockMvc.perform(patch("/api/course/course-cohorts/{cohortId}/professors/{professorId}",
                        cohort.getId(), pTitular2.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"active\": false}"))
                .andExpect(status().isOk());

        mockMvc.perform(patch("/api/course/course-cohorts/{cohortId}/professors/{professorId}",
                        cohort.getId(), pReadOnly.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"active\": false}"))
                .andExpect(status().isOk());

        mockMvc.perform(patch("/api/course/course-cohorts/{cohortId}/professors/{professorId}",
                        cohort.getId(), pGestor.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"active\": false}"))
                .andExpect(status().isOk());

        // 1. External professor with no assignment in cohort tries to reactivate -> 403 Forbidden
        MockMvc externalProfMockMvc = buildMockMvcForRole("PROFESSOR", externalProfId);
        externalProfMockMvc.perform(patch("/api/course/course-cohorts/{cohortId}/professors/{professorId}",
                        cohort.getId(), pReadOnly.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"active\": true}"))
                .andExpect(status().isForbidden());

        // 2. Titular professor tries to reactivate withdrawn gestor -> 403 Forbidden
        MockMvc profMockMvc = buildMockMvcForRole("PROFESSOR", titular1Id);
        profMockMvc.perform(patch("/api/course/course-cohorts/{cohortId}/professors/{professorId}",
                        cohort.getId(), pGestor.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"active\": true}"))
                .andExpect(status().isForbidden());

        // 3. Titular professor reactivates withdrawn titular professor -> 200 OK
        profMockMvc.perform(patch("/api/course/course-cohorts/{cohortId}/professors/{professorId}",
                        cohort.getId(), pTitular2.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"active\": true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("ACTIVE")));

        // 4. Titular professor reactivates read-only professor -> 200 OK
        profMockMvc.perform(patch("/api/course/course-cohorts/{cohortId}/professors/{professorId}",
                        cohort.getId(), pReadOnly.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"active\": true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("ACTIVE")));

        // 5. Trying to reactivate an already active professor -> 409 Conflict
        profMockMvc.perform(patch("/api/course/course-cohorts/{cohortId}/professors/{professorId}",
                        cohort.getId(), pReadOnly.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"active\": true}"))
                .andExpect(status().isConflict());

        // 6. Gestor reactivates withdrawn gestor -> 200 OK
        mockMvc.perform(patch("/api/course/course-cohorts/{cohortId}/professors/{professorId}",
                        cohort.getId(), pGestor.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"active\": true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("ACTIVE")));
    }
}
