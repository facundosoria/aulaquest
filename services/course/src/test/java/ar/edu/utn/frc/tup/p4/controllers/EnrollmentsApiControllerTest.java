package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentWithdrawal;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.entities.StudentRoster;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentWithdrawalRepository;
import ar.edu.utn.frc.tup.p4.services.kafka.KafkaEventPublisher;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import ar.edu.utn.frc.tup.p4.repositories.StudentRosterRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@Transactional
class EnrollmentsApiControllerTest {

    private static final String USER_ID = "2db91e4f-a408-4b4f-85ec-a68804984cad";

    private static final String INVITATION_CODE = "UTN-FRC-4K1-2026";

    private static final String STUDENT_NUMBER = "78945";

    private static final String ENROLLMENTS_PATH = "/api/course/enrollments";

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private EnrollmentRepository enrollmentRepository;

    @Autowired
    private StudentRosterRepository studentRosterRepository;

    // Sin mockear, cada publicacion bloquea 60s (max.block.ms) buscando un broker.
    @MockitoBean
    private KafkaEventPublisher eventPublisher;

    @Autowired
    private CourseCohortRepository courseCohortRepository;

    @Autowired
    private CourseCohortProfessorRepository courseCohortProfessorRepository;

    @Autowired
    private CourseBaseRepository courseBaseRepository;

    @Autowired
    private InstitutionRepository institutionRepository;

    @Autowired
    private EnrollmentWithdrawalRepository withdrawalRepository;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = buildMockMvcForRole("STUDENT");
        withdrawalRepository.deleteAll();
        enrollmentRepository.deleteAll();
        studentRosterRepository.deleteAll();
        courseCohortProfessorRepository.deleteAll();
        courseCohortRepository.deleteAll();
        courseBaseRepository.deleteAll();
        institutionRepository.deleteAll();
    }

    /**
     * Creates a secured MockMvc client that simulates a role received from the gateway.
     *
     * @param role role included by the gateway in the request headers
     * @return configured MockMvc client
     */
    private MockMvc buildMockMvcForRole(String role) {
        return MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .defaultRequest(post("/")
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", USER_ID)
                        .header("X-User-Roles", role))
                .build();
    }

    private CourseCohort persistCohort(CohortStatus status, String invitationCode) {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase courseBase = courseBaseRepository.save(
                TestOrganization.courseBase(institution, "Programacion IV", "Descripcion"));
        CourseCohort cohort = new CourseCohort(courseBase, LocalDate.of(2026, 4, 1), LocalDate.of(2026, 7, 31));
        cohort.setStatus(status);
        cohort.setInvitationCode(invitationCode);
        return courseCohortRepository.save(cohort);
    }

    private void persistRosterEntry(CourseCohort cohort, String studentNumber) {
        studentRosterRepository.save(StudentRoster.builder()
                .courseCohort(cohort)
                .studentNumber(studentNumber)
                .institutionalEmail(studentNumber + "@frc.utn.edu.ar")
                .active(true)
                .build());
    }

    private String requestBody(String invitationCode, String studentNumber) {
        return """
                {
                  "invitation_code": "%s",
                  "student_number": "%s"
                }
                """.formatted(invitationCode, studentNumber);
    }

    /**
     * Builds a student client whose authenticated identity is the given UUID.
     * The enrollment must always be created for this principal.
     *
     * @param studentId authenticated student identifier
     * @return configured MockMvc client
     */
    private MockMvc studentClient(UUID studentId) {
        return MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .defaultRequest(post("/")
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", studentId.toString())
                        .header("X-User-Roles", "STUDENT"))
                .build();
    }

    @Test
    void validatesAStudentListedInTheRoster() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE, INVITATION_CODE);
        persistRosterEntry(cohort, STUDENT_NUMBER);
        UUID studentId = UUID.randomUUID();

        studentClient(studentId).perform(post(ENROLLMENTS_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody(INVITATION_CODE, STUDENT_NUMBER)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id", notNullValue()))
                .andExpect(jsonPath("$.course_cohort_id", is(cohort.getId().toString())))
                .andExpect(jsonPath("$.student_id", is(studentId.toString())))
                .andExpect(jsonPath("$.student_number", is(STUDENT_NUMBER)))
                .andExpect(jsonPath("$.status", is("VALIDATED")))
                .andExpect(jsonPath("$.enrollment_type", is("ROSTER_MATCH")))
                .andExpect(jsonPath("$.final_academic_status", nullValue()))
                .andExpect(jsonPath("$.active", is(true)));

        List<Enrollment> stored = enrollmentRepository.findAll();
        assertEquals(1, stored.size());
        assertEquals(EnrollmentStatus.VALIDATED, stored.get(0).getStatus());
        assertEquals("ROSTER_MATCH", stored.get(0).getEnrollmentType());
        assertEquals(STUDENT_NUMBER, stored.get(0).getStudentNumber());
        assertEquals(studentId, stored.get(0).getStudentId());
    }

    @Test
    void keepsAStudentOutsideTheRosterPending() throws Exception {
        persistCohort(CohortStatus.ACTIVE, INVITATION_CODE);
        UUID studentId = UUID.randomUUID();

        studentClient(studentId).perform(post(ENROLLMENTS_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody(INVITATION_CODE, "00000")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status", is("PENDING")))
                .andExpect(jsonPath("$.enrollment_type", is("INVITATION_CODE")))
                .andExpect(jsonPath("$.student_number", is("00000")));

        Enrollment stored = enrollmentRepository.findAll().get(0);
        assertEquals(EnrollmentStatus.PENDING, stored.getStatus());
        assertEquals("00000", stored.getStudentNumber());
    }

    // Regresion del codigo manual: se guarda en mayusculas, el alumno lo puede tipear como sea.
    @Test
    void enrollsWithACustomCodeTypedInLowerCaseAndWithSpaces() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE, "MICODIGO-01");
        persistRosterEntry(cohort, STUDENT_NUMBER);

        studentClient(UUID.randomUUID()).perform(post(ENROLLMENTS_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody("  micodigo-01 ", STUDENT_NUMBER)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.course_cohort_id", is(cohort.getId().toString())))
                .andExpect(jsonPath("$.status", is("VALIDATED")));
    }

    @Test
    void rejectsTheCodeACohortHadBeforeItWasReplaced() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE, "CODIGO-VIEJO");
        cohort.setInvitationCode("CODIGO-NUEVO");
        courseCohortRepository.save(cohort);

        mockMvc.perform(post(ENROLLMENTS_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody("CODIGO-VIEJO", STUDENT_NUMBER)))
                .andExpect(status().isNotFound());

        assertEquals(0, enrollmentRepository.count());
    }

    @Test
    void rejectsAnInvitationCodeThatDoesNotExist() throws Exception {
        persistCohort(CohortStatus.ACTIVE, INVITATION_CODE);

        mockMvc.perform(post(ENROLLMENTS_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody("CODIGO-INVENTADO", STUDENT_NUMBER)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status", is(404)))
                .andExpect(jsonPath("$.code", is("COURSE_INVITATION_CODE_INVALID")));

        assertEquals(0, enrollmentRepository.count());
    }

    @Test
    void rejectsACohortThatIsStillInDraft() throws Exception {
        persistCohort(CohortStatus.DRAFT, INVITATION_CODE);

        mockMvc.perform(post(ENROLLMENTS_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody(INVITATION_CODE, STUDENT_NUMBER)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status", is(409)));

        assertEquals(0, enrollmentRepository.count());
    }

    @Test
    void rejectsASecondActiveEnrollmentForTheSameStudent() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE, INVITATION_CODE);
        persistRosterEntry(cohort, STUDENT_NUMBER);
        UUID studentId = UUID.randomUUID();
        String body = requestBody(INVITATION_CODE, STUDENT_NUMBER);
        MockMvc client = studentClient(studentId);

        client.perform(post(ENROLLMENTS_PATH).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());

        client.perform(post(ENROLLMENTS_PATH).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict());

        assertEquals(1, enrollmentRepository.count());
    }

    @Test
    void rejectsARequestWithoutInvitationCode() throws Exception {
        persistCohort(CohortStatus.ACTIVE, INVITATION_CODE);

        mockMvc.perform(post(ENROLLMENTS_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "student_number": "%s"
                                }
                                """.formatted(STUDENT_NUMBER)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").value("invitationCode: es obligatorio"));

        assertEquals(0, enrollmentRepository.count());
    }

    @Test
    void rejectsARequestWithoutStudentNumber() throws Exception {
        persistCohort(CohortStatus.ACTIVE, INVITATION_CODE);

        mockMvc.perform(post(ENROLLMENTS_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "invitation_code": "%s"
                                }
                                """.formatted(INVITATION_CODE)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").value("studentNumber: es obligatorio"));

        assertEquals(0, enrollmentRepository.count());
    }

    @Test
    void ignoresAStudentIdSentInTheBodyAndUsesTheAuthenticatedOne() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE, INVITATION_CODE);
        persistRosterEntry(cohort, STUDENT_NUMBER);
        UUID authenticatedStudent = UUID.randomUUID();
        UUID victim = UUID.randomUUID();

        studentClient(authenticatedStudent).perform(post(ENROLLMENTS_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "student_id": "%s",
                                  "invitation_code": "%s",
                                  "student_number": "%s"
                                }
                                """.formatted(victim, INVITATION_CODE, STUDENT_NUMBER)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.student_id", is(authenticatedStudent.toString())));

        Enrollment stored = enrollmentRepository.findAll().get(0);
        assertEquals(authenticatedStudent, stored.getStudentId());
        assertNotEquals(victim, stored.getStudentId());
    }

    @Test
    void rejectsAStudentThatClaimsAStudentNumberOwnedByAnotherStudent() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE, INVITATION_CODE);
        persistRosterEntry(cohort, STUDENT_NUMBER);
        UUID owner = UUID.randomUUID();
        UUID impostor = UUID.randomUUID();
        String body = requestBody(INVITATION_CODE, STUDENT_NUMBER);

        // El duenio legitimo se matricula primero y toma el legajo.
        studentClient(owner).perform(post(ENROLLMENTS_PATH)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status", is("VALIDATED")));

        // Otro alumno intenta usar el mismo legajo.
        studentClient(impostor).perform(post(ENROLLMENTS_PATH)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict());

        assertEquals(1, enrollmentRepository.count());
        assertEquals(owner, enrollmentRepository.findAll().get(0).getStudentId());
    }

    @Test
    void bindsTheRosterEntryToTheStudentThatClaimsIt() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE, INVITATION_CODE);
        persistRosterEntry(cohort, STUDENT_NUMBER);
        UUID studentId = UUID.randomUUID();

        studentClient(studentId).perform(post(ENROLLMENTS_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody(INVITATION_CODE, STUDENT_NUMBER)))
                .andExpect(status().isCreated());

        assertEquals(studentId, studentRosterRepository.findAll().get(0).getStudentId());
    }

    @Test
    void cannotEnrollSomebodyElseEvenAfterTheVictimIsKnown() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE, INVITATION_CODE);
        persistRosterEntry(cohort, STUDENT_NUMBER);
        UUID victim = UUID.randomUUID();
        UUID attacker = UUID.randomUUID();
        String body = requestBody(INVITATION_CODE, STUDENT_NUMBER);

        studentClient(attacker).perform(post(ENROLLMENTS_PATH)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());

        assertEquals(0, enrollmentRepository.findAll().stream()
                .filter(e -> victim.equals(e.getStudentId())).count());
    }

    @Test
    void rejectsARoleThatIsNotStudent() throws Exception {
        persistCohort(CohortStatus.ACTIVE, INVITATION_CODE);
        for (String role : List.of("PROFESSOR", "GESTOR", "ADMIN")) {
            buildMockMvcForRole(role).perform(post(ENROLLMENTS_PATH)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(requestBody(INVITATION_CODE, STUDENT_NUMBER)))
                    .andExpect(status().isForbidden());
        }

        assertEquals(0, enrollmentRepository.count());
    }

    private static final UUID PROFESSOR_ID = UUID.fromString(USER_ID);

    private void assignProfessor(CourseCohort cohort, CohortProfessorRole role) {
        courseCohortProfessorRepository.save(CourseCohortProfessor.builder()
                .courseCohort(cohort)
                .professorId(PROFESSOR_ID)
                .role(role)
                .active(true)
                .build());
    }

    private Enrollment persistPendingEnrollment(CourseCohort cohort) {
        Enrollment enrollment = new Enrollment(cohort, UUID.randomUUID(),
                "INVITATION_CODE", EnrollmentStatus.PENDING, UUID.randomUUID());
        enrollment.setStudentNumber("55555");
        return enrollmentRepository.save(enrollment);
    }

    private String approvePath(UUID enrollmentId) {
        return ENROLLMENTS_PATH + "/" + enrollmentId + "/approve-exception";
    }

    @Test
    void approvesAPendingEnrollmentWithAJustification() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE, INVITATION_CODE);
        assignProfessor(cohort, CohortProfessorRole.PROFESSOR);
        Enrollment enrollment = persistPendingEnrollment(cohort);

        buildMockMvcForRole("PROFESSOR").perform(post(approvePath(enrollment.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\": \"Cambio de comision autorizado\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("VALIDATED")))
                .andExpect(jsonPath("$.enrollment_type", is("MANUAL_TEACHER")))
                .andExpect(jsonPath("$.decision_reason", is("Cambio de comision autorizado")));

        Enrollment stored = enrollmentRepository.findById(enrollment.getId()).orElseThrow();
        assertEquals(EnrollmentStatus.VALIDATED, stored.getStatus());
        assertEquals("Cambio de comision autorizado", stored.getDecisionReason());
        assertEquals(PROFESSOR_ID, stored.getLastUpdatedUser());
        assertNotNull(stored.getLastUpdatedDatetime());
    }

    @Test
    void rejectsAnAdminApprovingBecauseItIsNotAManagementRoleAnymore() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE, INVITATION_CODE);
        Enrollment enrollment = persistPendingEnrollment(cohort);

        buildMockMvcForRole("ADMIN").perform(post(approvePath(enrollment.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\": \"Resuelto por el administrador\"}"))
                .andExpect(status().isForbidden());

        assertEquals(EnrollmentStatus.PENDING,
                enrollmentRepository.findById(enrollment.getId()).orElseThrow().getStatus());
    }

    @Test
    void rejectsAnApprovalWithoutReason() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE, INVITATION_CODE);
        assignProfessor(cohort, CohortProfessorRole.PROFESSOR);
        Enrollment enrollment = persistPendingEnrollment(cohort);

        buildMockMvcForRole("PROFESSOR").perform(post(approvePath(enrollment.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());

        assertEquals(EnrollmentStatus.PENDING,
                enrollmentRepository.findById(enrollment.getId()).orElseThrow().getStatus());
    }

    @Test
    void rejectsAnApprovalFromAReadOnlyProfessor() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE, INVITATION_CODE);
        assignProfessor(cohort, CohortProfessorRole.PROFESSOR_READ_ONLY);
        Enrollment enrollment = persistPendingEnrollment(cohort);

        buildMockMvcForRole("PROFESSOR").perform(post(approvePath(enrollment.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\": \"Intento sin permiso\"}"))
                .andExpect(status().isForbidden());

        assertEquals(EnrollmentStatus.PENDING,
                enrollmentRepository.findById(enrollment.getId()).orElseThrow().getStatus());
    }

    @Test
    void rejectsAnApprovalFromAProfessorNotAssignedToTheCohort() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE, INVITATION_CODE);
        Enrollment enrollment = persistPendingEnrollment(cohort);

        buildMockMvcForRole("PROFESSOR").perform(post(approvePath(enrollment.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\": \"No dicto esta cohorte\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void rejectsAnApprovalOfAnEnrollmentThatIsNotPending() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE, INVITATION_CODE);
        assignProfessor(cohort, CohortProfessorRole.GESTOR);
        Enrollment enrollment = persistPendingEnrollment(cohort);
        enrollment.setStatus(EnrollmentStatus.VALIDATED);
        enrollmentRepository.save(enrollment);

        buildMockMvcForRole("PROFESSOR").perform(post(approvePath(enrollment.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\": \"Ya estaba validada\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void rejectsAnApprovalOfAnEnrollmentThatDoesNotExist() throws Exception {
        persistCohort(CohortStatus.ACTIVE, INVITATION_CODE);

        buildMockMvcForRole("PROFESSOR").perform(post(approvePath(UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\": \"Matricula inexistente\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void rejectsAnApprovalFromAStudent() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE, INVITATION_CODE);
        Enrollment enrollment = persistPendingEnrollment(cohort);

        mockMvc.perform(post(approvePath(enrollment.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\": \"Me apruebo solo\"}"))
                .andExpect(status().isForbidden());
    }

    private String rejectPath(UUID enrollmentId) {
        return ENROLLMENTS_PATH + "/" + enrollmentId + "/reject";
    }

    @Test
    void rejectsAPendingEnrollmentWithAJustification() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE, INVITATION_CODE);
        assignProfessor(cohort, CohortProfessorRole.PROFESSOR);
        Enrollment enrollment = persistPendingEnrollment(cohort);

        buildMockMvcForRole("PROFESSOR").perform(post(rejectPath(enrollment.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\": \"No figura en el padron\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("REJECTED")))
                .andExpect(jsonPath("$.decision_reason", is("No figura en el padron")));

        Enrollment stored = enrollmentRepository.findById(enrollment.getId()).orElseThrow();
        assertEquals(EnrollmentStatus.REJECTED, stored.getStatus());
        assertEquals("No figura en el padron", stored.getDecisionReason());
        assertEquals(PROFESSOR_ID, stored.getLastUpdatedUser());
    }

    @Test
    void rejectsARejectionWithoutReason() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE, INVITATION_CODE);
        assignProfessor(cohort, CohortProfessorRole.PROFESSOR);
        Enrollment enrollment = persistPendingEnrollment(cohort);

        buildMockMvcForRole("PROFESSOR").perform(post(rejectPath(enrollment.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());

        assertEquals(EnrollmentStatus.PENDING,
                enrollmentRepository.findById(enrollment.getId()).orElseThrow().getStatus());
    }

    @Test
    void rejectsARejectionFromAReadOnlyProfessor() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE, INVITATION_CODE);
        assignProfessor(cohort, CohortProfessorRole.PROFESSOR_READ_ONLY);
        Enrollment enrollment = persistPendingEnrollment(cohort);

        buildMockMvcForRole("PROFESSOR").perform(post(rejectPath(enrollment.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\": \"Intento sin permiso\"}"))
                .andExpect(status().isForbidden());

        assertEquals(EnrollmentStatus.PENDING,
                enrollmentRepository.findById(enrollment.getId()).orElseThrow().getStatus());
    }

    @Test
    void rejectsARejectionFromAStudent() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE, INVITATION_CODE);
        Enrollment enrollment = persistPendingEnrollment(cohort);

        mockMvc.perform(post(rejectPath(enrollment.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\": \"Me rechazo solo\"}"))
                .andExpect(status().isForbidden());
    }

    private String enrollmentsListPath(UUID cohortId) {
        return "/api/course/course-cohorts/" + cohortId + "/enrollments";
    }

    @Test
    void listsPendingEnrollmentsForAnAssignedProfessor() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE, INVITATION_CODE);
        assignProfessor(cohort, CohortProfessorRole.PROFESSOR);
        Enrollment pending = persistPendingEnrollment(cohort);
        Enrollment validated = enrollmentRepository.save(new Enrollment(cohort, UUID.randomUUID(),
                "ROSTER_MATCH", EnrollmentStatus.VALIDATED, UUID.randomUUID()));

        buildMockMvcForRole("PROFESSOR").perform(get(enrollmentsListPath(cohort.getId()))
                        .param("status", "PENDING"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()", is(1)))
                .andExpect(jsonPath("$.content[0].id", is(pending.getId().toString())))
                .andExpect(jsonPath("$.content[0].student_number", is("55555")))
                .andExpect(jsonPath("$.total_elements", is(1)));

        assertNotNull(validated);
    }

    @Test
    void listsEveryEnrollmentWhenNoStatusFilterIsGiven() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE, INVITATION_CODE);
        assignProfessor(cohort, CohortProfessorRole.GESTOR);
        persistPendingEnrollment(cohort);
        enrollmentRepository.save(new Enrollment(cohort, UUID.randomUUID(),
                "ROSTER_MATCH", EnrollmentStatus.VALIDATED, UUID.randomUUID()));

        buildMockMvcForRole("GESTOR").perform(get(enrollmentsListPath(cohort.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements", is(2)));
    }

    @Test
    void allowsListingFromAReadOnlyProfessor() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE, INVITATION_CODE);
        assignProfessor(cohort, CohortProfessorRole.PROFESSOR_READ_ONLY);
        persistPendingEnrollment(cohort);

        buildMockMvcForRole("PROFESSOR").perform(get(enrollmentsListPath(cohort.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements", is(1)));
    }

    @Test
    void rejectsListingFromAProfessorNotAssignedToTheCohort() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE, INVITATION_CODE);
        persistPendingEnrollment(cohort);

        buildMockMvcForRole("PROFESSOR").perform(get(enrollmentsListPath(cohort.getId())))
                .andExpect(status().isForbidden());
    }

    @Test
    void rejectsListingFromAStudent() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE, INVITATION_CODE);
        persistPendingEnrollment(cohort);

        mockMvc.perform(get(enrollmentsListPath(cohort.getId())))
                .andExpect(status().isForbidden());
    }

    @Test
    void allowsListingFromAnAdmin() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE, INVITATION_CODE);
        persistPendingEnrollment(cohort);

        buildMockMvcForRole("ADMIN").perform(get(enrollmentsListPath(cohort.getId())))
                .andExpect(status().isOk());
    }

    @Test
    void allowsStudentToGetActiveEnrollments() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE, INVITATION_CODE);
        UUID studentId = UUID.randomUUID();

        Enrollment enrollment = Enrollment.builder()
                .courseCohort(cohort)
                .studentId(studentId)
                .status(EnrollmentStatus.VALIDATED)
                .enrollmentType("ROSTER_MATCH")
                .active(true)
                .build();
        enrollmentRepository.save(enrollment);

        MockMvc client = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();

        client.perform(get("/api/course/enrollments/me")
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", studentId.toString())
                        .header("X-User-Roles", "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].enrollment_id", is(enrollment.getId().toString())))
                .andExpect(jsonPath("$.content[0].cohort_id", is(cohort.getId().toString())))
                .andExpect(jsonPath("$.content[0].course_base_name", is("Programacion IV")))
                .andExpect(jsonPath("$.content[0].cohort_status", is("ACTIVE")))
                .andExpect(jsonPath("$.content[0].enrollment_status", is("VALIDATED")))
                .andExpect(jsonPath("$.page", is(0)))
                .andExpect(jsonPath("$.size", is(20)))
                .andExpect(jsonPath("$.total_elements", is(1)))
                .andExpect(jsonPath("$.total_pages", is(1)));
    }

    @Test
    void allowsStudentToGetActiveEnrollmentsWithPagination() throws Exception {
        UUID studentId = UUID.randomUUID();
        CourseCohort cohort1 = persistCohort(CohortStatus.ACTIVE, "CODE-PAG-1");
        CourseCohort cohort2 = persistCohort(CohortStatus.ACTIVE, "CODE-PAG-2");
        enrollmentRepository.save(Enrollment.createFromRoster(cohort1, studentId, "11111"));
        enrollmentRepository.save(Enrollment.createFromRoster(cohort2, studentId, "22222"));

        MockMvc client = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();

        client.perform(get("/api/course/enrollments/me")
                        .param("page", "0")
                        .param("size", "1")
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", studentId.toString())
                        .header("X-User-Roles", "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.page", is(0)))
                .andExpect(jsonPath("$.size", is(1)))
                .andExpect(jsonPath("$.total_elements", is(2)))
                .andExpect(jsonPath("$.total_pages", is(2)));

        client.perform(get("/api/course/enrollments/me")
                        .param("page", "1")
                        .param("size", "1")
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", studentId.toString())
                        .header("X-User-Roles", "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.page", is(1)))
                .andExpect(jsonPath("$.size", is(1)))
                .andExpect(jsonPath("$.total_elements", is(2)))
                .andExpect(jsonPath("$.total_pages", is(2)));
    }

    @Test
    void returnsEmptyListWhenStudentHasNoEnrollments() throws Exception {
        UUID studentId = UUID.randomUUID();

        MockMvc client = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();

        client.perform(get("/api/course/enrollments/me")
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", studentId.toString())
                        .header("X-User-Roles", "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(0)))
                .andExpect(jsonPath("$.page", is(0)))
                .andExpect(jsonPath("$.size", is(20)))
                .andExpect(jsonPath("$.total_elements", is(0)))
                .andExpect(jsonPath("$.total_pages", is(0)));
    }

    @Test
    void rejectsGetMyEnrollmentsWhenUnauthenticated() throws Exception {
        MockMvc client = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();

        client.perform(get("/api/course/enrollments/me"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsGetMyEnrollmentsFromNonStudentRole() throws Exception {
        for (String role : List.of("PROFESSOR", "GESTOR", "ADMIN")) {
            buildMockMvcForRole(role).perform(get("/api/course/enrollments/me"))
                    .andExpect(status().isForbidden());
        }
    }

    private Enrollment persistValidatedEnrollment(CourseCohort cohort) {
        return enrollmentRepository.save(Enrollment.createFromRoster(cohort, UUID.randomUUID(), "66666"));
    }

    private String withdrawPath(UUID enrollmentId) {
        return ENROLLMENTS_PATH + "/" + enrollmentId + "/withdraw";
    }

    @Test
    void withdrawsAnActiveEnrollmentAndRecordsTheWithdrawal() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE, INVITATION_CODE);
        assignProfessor(cohort, CohortProfessorRole.PROFESSOR);
        Enrollment enrollment = persistValidatedEnrollment(cohort);

        buildMockMvcForRole("PROFESSOR").perform(post(withdrawPath(enrollment.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\": \"Abandono de la cursada\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active", is(false)));

        Enrollment stored = enrollmentRepository.findById(enrollment.getId()).orElseThrow();
        assertEquals(false, stored.isActive());
        List<EnrollmentWithdrawal> withdrawals =
                withdrawalRepository.findByEnrollmentIdOrderByWithdrawalDatetimeAsc(enrollment.getId());
        assertEquals(1, withdrawals.size());
        assertEquals("Abandono de la cursada", withdrawals.get(0).getReason());
        assertEquals(PROFESSOR_ID, withdrawals.get(0).getPerformedByUser());
        assertNotNull(withdrawals.get(0).getWithdrawalDatetime());
    }

    @Test
    void letsAGestorWithdrawAnEnrollmentUnderItsOwnName() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE, INVITATION_CODE);
        assignProfessor(cohort, CohortProfessorRole.GESTOR);
        Enrollment enrollment = persistValidatedEnrollment(cohort);

        buildMockMvcForRole("GESTOR").perform(post(withdrawPath(enrollment.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\": \"Baja administrativa\"}"))
                .andExpect(status().isOk());

        List<EnrollmentWithdrawal> withdrawals =
                withdrawalRepository.findByEnrollmentIdOrderByWithdrawalDatetimeAsc(enrollment.getId());
        assertEquals(1, withdrawals.size());
        assertEquals(PROFESSOR_ID, withdrawals.get(0).getPerformedByUser());
    }

    @Test
    void rejectsAWithdrawalFromAReadOnlyProfessor() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE, INVITATION_CODE);
        assignProfessor(cohort, CohortProfessorRole.PROFESSOR_READ_ONLY);
        Enrollment enrollment = persistValidatedEnrollment(cohort);

        buildMockMvcForRole("PROFESSOR").perform(post(withdrawPath(enrollment.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\": \"Intento sin permiso\"}"))
                .andExpect(status().isForbidden());

        assertEquals(true, enrollmentRepository.findById(enrollment.getId()).orElseThrow().isActive());
        assertEquals(0, withdrawalRepository.count());
    }

    @Test
    void rejectsAWithdrawalWithoutReason() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE, INVITATION_CODE);
        assignProfessor(cohort, CohortProfessorRole.PROFESSOR);
        Enrollment enrollment = persistValidatedEnrollment(cohort);

        buildMockMvcForRole("PROFESSOR").perform(post(withdrawPath(enrollment.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());

        assertEquals(true, enrollmentRepository.findById(enrollment.getId()).orElseThrow().isActive());
    }

    @Test
    void rejectsAWithdrawalOfAnEnrollmentAlreadyWithdrawn() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE, INVITATION_CODE);
        assignProfessor(cohort, CohortProfessorRole.PROFESSOR);
        Enrollment enrollment = persistValidatedEnrollment(cohort);
        enrollment.deactivate();
        enrollmentRepository.save(enrollment);

        buildMockMvcForRole("PROFESSOR").perform(post(withdrawPath(enrollment.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\": \"Segunda baja\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void rejectsAWithdrawalOfAnEnrollmentThatDoesNotExist() throws Exception {
        buildMockMvcForRole("GESTOR").perform(post(withdrawPath(UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\": \"No existe\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void allowsWithdrawalFromStudentAssignedAsProfessor() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE, INVITATION_CODE);
        Enrollment enrollment = persistValidatedEnrollment(cohort);
        courseCohortProfessorRepository.save(
                new CourseCohortProfessor(cohort, UUID.fromString(USER_ID), CohortProfessorRole.PROFESSOR));

        mockMvc.perform(post(withdrawPath(enrollment.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\": \"Baja por inasistencias\"}"))
                .andExpect(status().isOk());

        List<EnrollmentWithdrawal> withdrawals =
                withdrawalRepository.findByEnrollmentIdOrderByWithdrawalDatetimeAsc(enrollment.getId());
        assertEquals(1, withdrawals.size());
        assertEquals("Baja por inasistencias", withdrawals.get(0).getReason());
        assertEquals(UUID.fromString(USER_ID), withdrawals.get(0).getPerformedByUser());
    }

    @Test
    void rejectsAWithdrawalFromAStudent() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE, INVITATION_CODE);
        Enrollment enrollment = persistValidatedEnrollment(cohort);

        mockMvc.perform(post(withdrawPath(enrollment.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\": \"Me doy de baja solo\"}"))
                .andExpect(status().isForbidden());
    }

    private String reactivatePath(UUID enrollmentId) {
        return ENROLLMENTS_PATH + "/" + enrollmentId + "/reactivate";
    }

    @Test
    void reactivatesAWithdrawnEnrollment() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE, INVITATION_CODE);
        assignProfessor(cohort, CohortProfessorRole.PROFESSOR);
        Enrollment enrollment = persistValidatedEnrollment(cohort);
        enrollment.deactivate();
        enrollmentRepository.save(enrollment);

        buildMockMvcForRole("PROFESSOR").perform(post(reactivatePath(enrollment.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active", is(true)));

        Enrollment stored = enrollmentRepository.findById(enrollment.getId()).orElseThrow();
        assertEquals(true, stored.isActive());
    }

    @Test
    void rejectsReactivatingAlreadyActiveEnrollment() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE, INVITATION_CODE);
        assignProfessor(cohort, CohortProfessorRole.PROFESSOR);
        Enrollment enrollment = persistValidatedEnrollment(cohort);

        buildMockMvcForRole("PROFESSOR").perform(post(reactivatePath(enrollment.getId())))
                .andExpect(status().isConflict());
    }

    @Test
    void rejectsReactivatingNonExistentEnrollment() throws Exception {
        buildMockMvcForRole("GESTOR").perform(post(reactivatePath(UUID.randomUUID())))
                .andExpect(status().isNotFound());
    }

    @Test
    void rejectsReactivationFromAStudent() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE, INVITATION_CODE);
        Enrollment enrollment = persistValidatedEnrollment(cohort);
        enrollment.deactivate();
        enrollmentRepository.save(enrollment);

        mockMvc.perform(post(reactivatePath(enrollment.getId())))
                .andExpect(status().isForbidden());
    }
}
