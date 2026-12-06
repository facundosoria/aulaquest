package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.clients.ChallengeAttemptsClient;
import ar.edu.utn.frc.tup.p4.clients.LlmPendingEvaluationsClient;
import ar.edu.utn.frc.tup.p4.clients.PendingEvaluations;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.entities.SystemParameter;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import ar.edu.utn.frc.tup.p4.repositories.SystemParameterRepository;
import ar.edu.utn.frc.tup.p4.services.kafka.KafkaEventPublisher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Carga del estado academico final (#239): sin esto ninguna cohorte con alumnos validados
 * se puede archivar. Corre real salvo los clientes externos que pide el archivado.
 */
@SpringBootTest
@Transactional
class FinalAcademicStatusApiTest {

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
    private EnrollmentRepository enrollmentRepository;

    @Autowired
    private SystemParameterRepository systemParameterRepository;

    @MockitoBean
    private ChallengeAttemptsClient challengeAttemptsClient;

    @MockitoBean
    private LlmPendingEvaluationsClient pendingEvaluationsClient;

    @MockitoBean
    private KafkaEventPublisher eventPublisher;

    private CourseCohort cohort;

    @BeforeEach
    void setUp() {
        LocalDateTime seeded = LocalDateTime.of(2026, 1, 1, 0, 0);
        String[] codes = {"PROMOTED", "REGULAR", "NOT_REGULAR", "DROPPED_OUT"};
        for (int index = 0; index < codes.length; index++) {
            systemParameterRepository.save(SystemParameter.builder()
                    .category(SystemParameter.FINAL_ACADEMIC_STATUS)
                    .code(codes[index])
                    .name(codes[index])
                    .createdDatetime(seeded.plusMinutes(index))
                    .active(true)
                    .build());
        }
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase courseBase = courseBaseRepository.save(TestOrganization.courseBase(institution, "Programacion IV", null));
        CourseCohort created = new CourseCohort(courseBase, LocalDate.of(2026, 4, 1), LocalDate.of(2026, 7, 31));
        created.setStatus(CohortStatus.ACTIVE);
        cohort = courseCohortRepository.save(created);
        when(challengeAttemptsClient.countOpenAttempts(any(), any())).thenReturn(0L);
        when(pendingEvaluationsClient.countPending(any(), any())).thenReturn(new PendingEvaluations(0L, null));
    }

    // CA1: con todas las matriculas VALIDATED cargadas, el archivado deja de responder MISSING_FINAL_ACADEMIC_STATUS.
    @Test
    void settingEveryStatusUnblocksTheArchive() throws Exception {
        Enrollment first = enroll(EnrollmentStatus.VALIDATED);
        Enrollment second = enroll(EnrollmentStatus.VALIDATED);
        UUID gestor = UUID.randomUUID();
        assignProfessor(gestor, CohortProfessorRole.GESTOR);

        clientFor(gestor, "GESTOR").perform(post(archivePath()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code", is("MISSING_FINAL_ACADEMIC_STATUS")));

        setStatuses(gestor, "GESTOR", item(first, "PROMOTED"), item(second, "REGULAR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.items[0].id", is(first.getId().toString())))
                .andExpect(jsonPath("$.items[0].final_academic_status", is("PROMOTED")))
                .andExpect(jsonPath("$.items[1].final_academic_status", is("REGULAR")));

        Enrollment saved = enrollmentRepository.findById(first.getId()).orElseThrow();
        assertEquals(gestor, saved.getLastUpdatedUser());

        clientFor(gestor, "GESTOR").perform(post(archivePath()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("ARCHIVED")));
    }

    // CA2: el listado de matriculas devuelve el estado cargado.
    @Test
    void theCohortListingShowsTheStatus() throws Exception {
        Enrollment enrollment = enroll(EnrollmentStatus.VALIDATED);
        UUID gestor = UUID.randomUUID();
        setStatuses(gestor, "GESTOR", item(enrollment, "NOT_REGULAR")).andExpect(status().isOk());

        clientFor(gestor, "GESTOR").perform(get("/api/course/course-cohorts/" + cohort.getId() + "/enrollments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].final_academic_status", is("NOT_REGULAR")));
    }

    // Se puede guardar de a partes y corregir: el ultimo valor gana y los que no vienen quedan igual.
    @Test
    void aLaterCallCorrectsOnlyTheEnrollmentsItSends() throws Exception {
        Enrollment first = enroll(EnrollmentStatus.VALIDATED);
        Enrollment second = enroll(EnrollmentStatus.VALIDATED);
        UUID gestor = UUID.randomUUID();
        setStatuses(gestor, "GESTOR", item(first, "PROMOTED"), item(second, "REGULAR")).andExpect(status().isOk());

        setStatuses(gestor, "GESTOR", item(first, "DROPPED_OUT")).andExpect(status().isOk());

        assertEquals("DROPPED_OUT", enrollmentRepository.findById(first.getId()).orElseThrow().getFinalAcademicStatus());
        assertEquals("REGULAR", enrollmentRepository.findById(second.getId()).orElseThrow().getFinalAcademicStatus());
    }

    @Test
    void aProfessorWithWritePermissionCanSetThem() throws Exception {
        UUID professorId = UUID.randomUUID();
        assignProfessor(professorId, CohortProfessorRole.PROFESSOR);
        Enrollment enrollment = enroll(EnrollmentStatus.VALIDATED);

        setStatuses(professorId, "PROFESSOR", item(enrollment, "REGULAR")).andExpect(status().isOk());
    }

    // CA3: PROFESSOR_READ_ONLY recibe 403.
    @Test
    void aReadOnlyProfessorIsForbidden() throws Exception {
        UUID professorId = UUID.randomUUID();
        assignProfessor(professorId, CohortProfessorRole.PROFESSOR_READ_ONLY);
        Enrollment enrollment = enroll(EnrollmentStatus.VALIDATED);

        setStatuses(professorId, "PROFESSOR", item(enrollment, "REGULAR"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code", is("FORBIDDEN")));
        assertNull(enrollmentRepository.findById(enrollment.getId()).orElseThrow().getFinalAcademicStatus());
    }

    @Test
    void aStudentIsForbidden() throws Exception {
        Enrollment enrollment = enroll(EnrollmentStatus.VALIDATED);

        setStatuses(enrollment.getStudentId(), "STUDENT", item(enrollment, "PROMOTED"))
                .andExpect(status().isForbidden());
    }

    @Test
    void anUnknownCohortIsNotFound() throws Exception {
        clientFor(UUID.randomUUID(), "GESTOR")
                .perform(put("/api/course/course-cohorts/" + UUID.randomUUID() + "/final-academic-statuses")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(item(UUID.randomUUID(), "PROMOTED"))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code", is("NOT_FOUND")));
    }

    // CA3: una cohorte archivada responde 409.
    @Test
    void anArchivedCohortIsAConflict() throws Exception {
        Enrollment enrollment = enroll(EnrollmentStatus.VALIDATED);
        cohort.setStatus(CohortStatus.ARCHIVED);
        courseCohortRepository.save(cohort);

        setStatuses(UUID.randomUUID(), "GESTOR", item(enrollment, "PROMOTED"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code", is("COURSE_COHORT_NOT_ACTIVE")));
    }

    // CA4: un valor invalido no guarda nada del lote.
    @Test
    void anInvalidValueSavesNothing() throws Exception {
        Enrollment first = enroll(EnrollmentStatus.VALIDATED);
        Enrollment second = enroll(EnrollmentStatus.VALIDATED);

        setStatuses(UUID.randomUUID(), "GESTOR", item(first, "PROMOTED"), item(second, "APROBADO"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("VALIDATION_ERROR")))
                .andExpect(jsonPath("$.errors", hasSize(1)))
                .andExpect(jsonPath("$.errors[0].field", is("items[1].final_academic_status")))
                .andExpect(jsonPath("$.errors[0].code", is("VALIDATION_INVALID_VALUE")))
                .andExpect(jsonPath("$.errors[0].params.allowed",
                        contains("PROMOTED", "REGULAR", "NOT_REGULAR", "DROPPED_OUT")));

        assertNull(enrollmentRepository.findById(first.getId()).orElseThrow().getFinalAcademicStatus());
    }

    @Test
    void anEmptyBatchIsInvalid() throws Exception {
        setStatuses(UUID.randomUUID(), "GESTOR")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("VALIDATION_ERROR")))
                .andExpect(jsonPath("$.errors[0].field", is("items")));
    }

    @Test
    void aRepeatedEnrollmentIsInvalid() throws Exception {
        Enrollment enrollment = enroll(EnrollmentStatus.VALIDATED);

        setStatuses(UUID.randomUUID(), "GESTOR", item(enrollment, "PROMOTED"), item(enrollment, "REGULAR"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field", is("items[1].enrollment_id")))
                .andExpect(jsonPath("$.errors[0].code", is("VALIDATION_DUPLICATE")));
    }

    // Una matricula PENDING no se puede cerrar, y el lote entero se descarta.
    @Test
    void aNotValidatedEnrollmentIsNotFinalizable() throws Exception {
        Enrollment validated = enroll(EnrollmentStatus.VALIDATED);
        Enrollment pending = enroll(EnrollmentStatus.PENDING);

        setStatuses(UUID.randomUUID(), "GESTOR", item(validated, "PROMOTED"), item(pending, "REGULAR"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code", is("COURSE_ENROLLMENT_NOT_FINALIZABLE")))
                .andExpect(jsonPath("$.params.enrollmentId", is(pending.getId().toString())));

        assertNull(enrollmentRepository.findById(validated.getId()).orElseThrow().getFinalAcademicStatus());
    }

    @Test
    void anEnrollmentOfAnotherCohortIsNotFinalizable() throws Exception {
        CourseCohort other = new CourseCohort(cohort.getCourseBase(), LocalDate.of(2027, 4, 1), LocalDate.of(2027, 7, 31));
        other.setStatus(CohortStatus.ACTIVE);
        other = courseCohortRepository.save(other);
        UUID studentId = UUID.randomUUID();
        Enrollment foreign = enrollmentRepository.save(new Enrollment(
                other, studentId, Enrollment.TYPE_INVITATION_CODE, EnrollmentStatus.VALIDATED, studentId));

        setStatuses(UUID.randomUUID(), "GESTOR", item(foreign, "PROMOTED"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code", is("COURSE_ENROLLMENT_NOT_FINALIZABLE")));
    }

    @Test
    void anUnassignedGestorIsForbidden() throws Exception {
        Enrollment enrollment = enroll(EnrollmentStatus.VALIDATED);

        clientFor(UUID.randomUUID(), "GESTOR")
                .perform(put("/api/course/course-cohorts/" + cohort.getId() + "/final-academic-statuses")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(item(enrollment, "PROMOTED"))))
                .andExpect(status().isForbidden());
    }

    private String archivePath() {
        return "/api/course/course-cohorts/" + cohort.getId() + "/archive";
    }

    private ResultActions setStatuses(UUID userId, String role, String... items) throws Exception {
        if ("GESTOR".equals(role)) {
            assignProfessor(userId, CohortProfessorRole.GESTOR);
        }
        return clientFor(userId, role)
                .perform(put("/api/course/course-cohorts/" + cohort.getId() + "/final-academic-statuses")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(items)));
    }

    private static String body(String... items) {
        return "{\"items\":[" + String.join(",", items) + "]}";
    }

    private static String item(Enrollment enrollment, String status) {
        return item(enrollment.getId(), status);
    }

    private static String item(UUID enrollmentId, String status) {
        return "{\"enrollment_id\":\"" + enrollmentId + "\",\"final_academic_status\":\"" + status + "\"}";
    }

    private Enrollment enroll(EnrollmentStatus status) {
        UUID studentId = UUID.randomUUID();
        return enrollmentRepository.save(new Enrollment(
                cohort, studentId, Enrollment.TYPE_INVITATION_CODE, status, studentId));
    }

    private void assignProfessor(UUID professorId, CohortProfessorRole role) {
        courseCohortProfessorRepository.save(CourseCohortProfessor.builder()
                .courseCohort(cohort)
                .professorId(professorId)
                .role(role)
                .active(true)
                .build());
    }

    private MockMvc clientFor(UUID userId, String role) {
        return MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .defaultRequest(post("/")
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", userId.toString())
                        .header("X-User-Roles", role))
                .build();
    }
}
