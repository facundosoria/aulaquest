package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.clients.ChallengeAttemptsClient;
import ar.edu.utn.frc.tup.p4.clients.LlmPendingEvaluationsClient;
import ar.edu.utn.frc.tup.p4.clients.PendingEvaluations;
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
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseCohortArchived;
import ar.edu.utn.frc.tup.p4.repositories.CourseActivityRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseSectionRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import ar.edu.utn.frc.tup.p4.services.kafka.KafkaEventPublisher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Archivado de cohorte (US-06), escenarios tomados de los CA y el BDD de la US.
 * Motor de Desafios y el evaluador son externos, asi que se reemplazan sus clientes; el resto
 * (permisos, matriculas, cuestionarios y el cambio de estado) corre real.
 */
@SpringBootTest
@Transactional
@RecordApplicationEvents
class CourseCohortArchiveApiTest {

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
    private CourseSectionRepository courseSectionRepository;

    @Autowired
    private CourseActivityRepository courseActivityRepository;

    @MockitoBean
    private ChallengeAttemptsClient challengeAttemptsClient;

    @MockitoBean
    private LlmPendingEvaluationsClient pendingEvaluationsClient;

    @MockitoBean
    private KafkaEventPublisher eventPublisher;

    @Autowired
    private ApplicationEvents applicationEvents;

    private CourseCohort cohort;

    @BeforeEach
    void setUp() {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase courseBase = courseBaseRepository.save(TestOrganization.courseBase(institution, "Programacion IV", null));
        CourseCohort created = new CourseCohort(courseBase, LocalDate.of(2026, 4, 1), LocalDate.of(2026, 7, 31));
        created.setStatus(CohortStatus.ACTIVE);
        cohort = courseCohortRepository.save(created);
        when(challengeAttemptsClient.countOpenAttempts(any(), any())).thenReturn(0L);
        when(pendingEvaluationsClient.countPending(any(), any())).thenReturn(new PendingEvaluations(0L, null));
    }

    // Escenario 1 / CA1: cumple todo, pasa a ARCHIVED.
    @Test
    void archivesAnActiveCohortThatMeetsEveryRule() throws Exception {
        enroll(EnrollmentStatus.VALIDATED, "REGULAR");
        enroll(EnrollmentStatus.VALIDATED, "PROMOTED");

        archiveAs(UUID.randomUUID(), "GESTOR")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id", is(cohort.getId().toString())))
                .andExpect(jsonPath("$.status", is("ARCHIVED")));

        assertEquals(CohortStatus.ARCHIVED, reloadStatus());
    }

    // Archivar libera el codigo de invitacion: otra cohorte activa lo puede tomar.
    @Test
    void archivingReleasesTheInvitationCodeForAnotherCohort() throws Exception {
        cohort.setInvitationCode("PIV-2026");
        courseCohortRepository.save(cohort);
        CourseCohort next = new CourseCohort(cohort.getCourseBase(), LocalDate.of(2027, 4, 1), LocalDate.of(2027, 7, 31));
        next.setStatus(CohortStatus.ACTIVE);
        next.setInvitationCode("CODIGOPREVIO");
        next = courseCohortRepository.save(next);

        archiveAs(UUID.randomUUID(), "GESTOR")
                .andExpect(status().isOk());
        assertNull(courseCohortRepository.findById(cohort.getId()).orElseThrow().getInvitationCode());

        UUID gestorId = UUID.randomUUID();
        courseCohortProfessorRepository.save(CourseCohortProfessor.builder()
                .courseCohort(next)
                .professorId(gestorId)
                .role(CohortProfessorRole.GESTOR)
                .active(true)
                .build());
        clientFor(gestorId, "GESTOR")
                .perform(put("/api/course/course-cohorts/" + next.getId() + "/invitation-code")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"invitation_code\":\"piv-2026\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.invitation_code", is("PIV-2026")));
    }

    // CA4: al archivar se publica COURSE_COHORT_ARCHIVED con {courseCohortId, courseBaseId, archivedAt}.
    @Test
    void archivingAnnouncesTheCohortWithItsCourseBase() throws Exception {
        archiveAs(UUID.randomUUID(), "GESTOR").andExpect(status().isOk());

        List<CourseCohortArchived> events = applicationEvents.stream(CourseCohortArchived.class).toList();
        assertEquals(1, events.size());
        CourseCohortArchived event = events.get(0);
        assertEquals(cohort.getId(), event.courseCohortId());
        assertEquals(cohort.getCourseBase().getId(), event.courseBaseId());
        assertNotNull(event.archivedAt());
    }

    @Test
    void archiveEventAggregatesAdditionalLiteralStatusAndExcludesMissingInactiveAndWithdrawnEnrollments() throws Exception {
        enroll(EnrollmentStatus.VALIDATED, "PROMOTED");
        enroll(EnrollmentStatus.VALIDATED, "REGULAR");
        enroll(EnrollmentStatus.VALIDATED, "CUSTOM_STATUS");
        Enrollment missingStatus = enroll(EnrollmentStatus.VALIDATED, null);
        missingStatus.withdraw(UUID.randomUUID());
        enrollmentRepository.save(missingStatus);
        Enrollment inactive = enroll(EnrollmentStatus.VALIDATED, "DROPPED_OUT");
        inactive.setActive(false);
        enrollmentRepository.save(inactive);
        Enrollment withdrawn = enroll(EnrollmentStatus.VALIDATED, "DROPPED_OUT");
        withdrawn.withdraw(UUID.randomUUID());
        enrollmentRepository.save(withdrawn);

        archiveAs(UUID.randomUUID(), "GESTOR").andExpect(status().isOk());

        CourseCohortArchived event = applicationEvents.stream(CourseCohortArchived.class).findFirst().orElseThrow();
        assertEquals(Map.of("PROMOTED", 1L, "REGULAR", 1L, "CUSTOM_STATUS", 1L),
                event.finalAcademicStatusCounts());
        assertEquals(3L, event.validatedEnrollments());
        assertEquals(3L, event.finalAcademicStatusCounts().values().stream().mapToLong(Long::longValue).sum());
    }

    @Test
    void archiveWithValidatedEnrollmentWithoutFinalStatusReturnsConflict() throws Exception {
        enroll(EnrollmentStatus.VALIDATED, "PROMOTED");
        enroll(EnrollmentStatus.VALIDATED, null);

        archiveAs(UUID.randomUUID(), "GESTOR")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code", is("MISSING_FINAL_ACADEMIC_STATUS")));

        assertEquals(0, applicationEvents.stream(CourseCohortArchived.class).count());
    }

    @Test
    void archiveEventHasEmptyCountsAndZeroDenominatorWithoutValidatedEnrollments() throws Exception {
        enroll(EnrollmentStatus.REJECTED, "PROMOTED");
        Enrollment withdrawn = enroll(EnrollmentStatus.VALIDATED, "DROPPED_OUT");
        withdrawn.withdraw(UUID.randomUUID());
        enrollmentRepository.save(withdrawn);

        archiveAs(UUID.randomUUID(), "GESTOR").andExpect(status().isOk());

        CourseCohortArchived event = applicationEvents.stream(CourseCohortArchived.class).findFirst().orElseThrow();
        assertEquals(Map.of(), event.finalAcademicStatusCounts());
        assertEquals(0L, event.validatedEnrollments());
    }

    // #136: the archive notice is for the staff and the enrolled students, not for whoever archived.
    @Test
    void archivingAddressesTheStaffAndTheEnrolledStudentsButNotTheActor() throws Exception {
        UUID actor = UUID.randomUUID();
        UUID otherProfessor = UUID.randomUUID();
        assignProfessor(actor, CohortProfessorRole.GESTOR);
        assignProfessor(otherProfessor, CohortProfessorRole.PROFESSOR_READ_ONLY);
        Enrollment first = enroll(EnrollmentStatus.VALIDATED, "REGULAR");
        Enrollment second = enroll(EnrollmentStatus.VALIDATED, "PROMOTED");

        archiveAs(actor, "GESTOR").andExpect(status().isOk());

        CourseCohortArchived event = applicationEvents.stream(CourseCohortArchived.class).findFirst().orElseThrow();
        assertEquals(actor, event.actorId());
        assertEquals(Set.of(otherProfessor, first.getStudentId(), second.getStudentId()),
                Set.copyOf(event.userIds()));
        assertEquals(3, event.userIds().size());
    }

    @Test
    void aRejectedArchiveAnnouncesNothing() throws Exception {
        enroll(EnrollmentStatus.PENDING, null);
        expectConflict("PENDING_ENROLLMENTS");

        when(challengeAttemptsClient.countOpenAttempts(cohort.getId(), TestOrganization.ID))
                .thenThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Motor down"));
        enrollmentRepository.deleteAll(enrollmentRepository.findAll().stream()
                .filter(enrollment -> enrollment.getCourseCohort().getId().equals(cohort.getId()))
                .toList());
        archiveAs(UUID.randomUUID(), "GESTOR").andExpect(status().isServiceUnavailable());

        assertEquals(0, applicationEvents.stream(CourseCohortArchived.class).count());
    }

    @Test
    void aProfessorWithWritePermissionCanArchive() throws Exception {
        UUID professorId = UUID.randomUUID();
        assignProfessor(professorId, CohortProfessorRole.PROFESSOR);

        archiveAs(professorId, "PROFESSOR").andExpect(status().isOk());

        assertEquals(CohortStatus.ARCHIVED, reloadStatus());
    }

    @Test
    void aReadOnlyProfessorCannotArchive() throws Exception {
        UUID professorId = UUID.randomUUID();
        assignProfessor(professorId, CohortProfessorRole.PROFESSOR_READ_ONLY);

        archiveAs(professorId, "PROFESSOR").andExpect(status().isForbidden());

        assertEquals(CohortStatus.ACTIVE, reloadStatus());
    }

    @Test
    void aProfessorNotAssignedToTheCohortCannotArchive() throws Exception {
        archiveAs(UUID.randomUUID(), "PROFESSOR").andExpect(status().isForbidden());

        assertEquals(CohortStatus.ACTIVE, reloadStatus());
    }

    @Test
    void anUnknownCohortIsNotFound() throws Exception {
        clientFor(UUID.randomUUID(), "GESTOR")
                .perform(post("/api/course/course-cohorts/" + UUID.randomUUID() + "/archive"))
                .andExpect(status().isNotFound());
    }

    // CA2: cada validacion rechaza con 409 y su motivo.
    @Test
    void aDraftCohortCannotBeArchived() throws Exception {
        cohort.setStatus(CohortStatus.DRAFT);
        courseCohortRepository.save(cohort);

        expectConflict("COHORT_NOT_ACTIVE");
    }

    @Test
    void anAlreadyArchivedCohortCannotBeArchivedAgain() throws Exception {
        archiveAs(UUID.randomUUID(), "GESTOR").andExpect(status().isOk());

        expectConflict("COHORT_NOT_ACTIVE");
    }

    @Test
    void aPendingEnrollmentRequestBlocksTheArchive() throws Exception {
        enroll(EnrollmentStatus.VALIDATED, "REGULAR");
        enroll(EnrollmentStatus.PENDING, null);

        expectConflict("PENDING_ENROLLMENTS");
    }

    // Escenario 2: matricula sin situacion final.
    @Test
    void anEnrollmentWithoutFinalStatusBlocksTheArchive() throws Exception {
        enroll(EnrollmentStatus.VALIDATED, "REGULAR");
        enroll(EnrollmentStatus.VALIDATED, null);

        expectConflict("MISSING_FINAL_ACADEMIC_STATUS");
    }

    @Test
    void withdrawnAndRejectedEnrollmentsDoNotNeedAFinalStatus() throws Exception {
        enroll(EnrollmentStatus.REJECTED, null);
        Enrollment withdrawn = enroll(EnrollmentStatus.VALIDATED, null);
        withdrawn.withdraw(UUID.randomUUID());
        enrollmentRepository.save(withdrawn);

        archiveAs(UUID.randomUUID(), "GESTOR").andExpect(status().isOk());
    }



    // Escenario 2: evaluacion abierta en Motor.
    @Test
    void openChallengeAttemptsInMotorBlockTheArchive() throws Exception {
        when(challengeAttemptsClient.countOpenAttempts(cohort.getId(), TestOrganization.ID)).thenReturn(2L);

        expectConflict("OPEN_CHALLENGE_ATTEMPTS");
    }

    // Escenario 3 / CA3: Motor caido, 503 y la cohorte sigue activa.
    @Test
    void anUnavailableMotorRejectsWith503AndKeepsTheCohortActive() throws Exception {
        when(challengeAttemptsClient.countOpenAttempts(cohort.getId(), TestOrganization.ID))
                .thenThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Motor down"));

        archiveAs(UUID.randomUUID(), "GESTOR").andExpect(status().isServiceUnavailable());

        assertEquals(CohortStatus.ACTIVE, reloadStatus());
    }

    @Test
    void motorIsNotAskedWhenCursosAlreadyRejects() throws Exception {
        enroll(EnrollmentStatus.PENDING, null);

        expectConflict("PENDING_ENROLLMENTS");

        verify(challengeAttemptsClient, never()).countOpenAttempts(any(), any());
    }

    // Pedido del evaluador (Tema 07): no cerrar con intentos sin nota.
    @Test
    void pendingEvaluationsInTheEvaluatorBlockTheArchiveWithTheSnapshot() throws Exception {
        when(pendingEvaluationsClient.countPending(cohort.getId(), TestOrganization.ID)).thenReturn(
                new PendingEvaluations(3L, OffsetDateTime.parse("2026-10-08T14:30:00Z")));

        expectConflict("PENDING_LLM_EVALUATIONS")
                .andExpect(jsonPath("$.pending_count", is(3)))
                .andExpect(jsonPath("$.oldest_pending_at", is("2026-10-08T14:30:00Z")))
                .andExpect(jsonPath("$.detail", containsString("3 evaluation(s)")));

        assertEquals(0, applicationEvents.stream(CourseCohortArchived.class).count());
    }

    @Test
    void pendingEvaluationsWithoutOldestDateStillBlock() throws Exception {
        when(pendingEvaluationsClient.countPending(cohort.getId(), TestOrganization.ID))
                .thenReturn(new PendingEvaluations(1L, null));

        expectConflict("PENDING_LLM_EVALUATIONS")
                .andExpect(jsonPath("$.pending_count", is(1)))
                .andExpect(jsonPath("$.oldest_pending_at").doesNotExist());
    }

    @Test
    void anUnavailableEvaluatorRejectsWith503AndKeepsTheCohortActive() throws Exception {
        when(pendingEvaluationsClient.countPending(cohort.getId(), TestOrganization.ID))
                .thenThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "llm down"));

        archiveAs(UUID.randomUUID(), "GESTOR").andExpect(status().isServiceUnavailable());

        assertEquals(CohortStatus.ACTIVE, reloadStatus());
        assertEquals(0, applicationEvents.stream(CourseCohortArchived.class).count());
    }

    @Test
    void anEvaluatorThatRejectsTheCredentialsRejectsWith502AndKeepsTheCohortActive() throws Exception {
        when(pendingEvaluationsClient.countPending(cohort.getId(), TestOrganization.ID))
                .thenThrow(new ResponseStatusException(HttpStatus.BAD_GATEWAY, "llm rejected"));

        archiveAs(UUID.randomUUID(), "GESTOR").andExpect(status().isBadGateway());

        assertEquals(CohortStatus.ACTIVE, reloadStatus());
    }

    @Test
    void theEvaluatorIsAskedOnEveryArchiveAttempt() throws Exception {
        when(pendingEvaluationsClient.countPending(cohort.getId(), TestOrganization.ID))
                .thenReturn(new PendingEvaluations(2L, null))
                .thenReturn(new PendingEvaluations(0L, null));

        expectConflict("PENDING_LLM_EVALUATIONS");
        archiveAs(UUID.randomUUID(), "GESTOR").andExpect(status().isOk());

        verify(pendingEvaluationsClient, times(2)).countPending(cohort.getId(), TestOrganization.ID);
        assertEquals(CohortStatus.ARCHIVED, reloadStatus());
    }

    @Test
    void theEvaluatorIsNotAskedWhenCursosAlreadyRejects() throws Exception {
        enroll(EnrollmentStatus.PENDING, null);

        expectConflict("PENDING_ENROLLMENTS");

        verifyNoInteractions(pendingEvaluationsClient);
    }

    @Test
    void theEvaluatorIsNotAskedWhenMotorAlreadyRejects() throws Exception {
        when(challengeAttemptsClient.countOpenAttempts(cohort.getId(), TestOrganization.ID)).thenReturn(1L);

        expectConflict("OPEN_CHALLENGE_ATTEMPTS")
                .andExpect(jsonPath("$.pending_count").doesNotExist());

        verifyNoInteractions(pendingEvaluationsClient);
    }

    private ResultActions expectConflict(String code) throws Exception {
        CohortStatus before = reloadStatus();
        ResultActions result = archiveAs(UUID.randomUUID(), "GESTOR");
        result.andExpect(status().isConflict())
                .andExpect(jsonPath("$.status", is(409)))
                .andExpect(jsonPath("$.code", is(code)))
                .andExpect(jsonPath("$.type", is("https://tpi.utn.frc/errors/"
                        + code.toLowerCase(Locale.ROOT).replace('_', '-'))));
        assertEquals(before, reloadStatus());
        return result;
    }

    private ResultActions archiveAs(UUID userId, String role) throws Exception {
        if ("GESTOR".equals(role)) {
            assignProfessor(userId, CohortProfessorRole.GESTOR);
        }
        return clientFor(userId, role)
                .perform(post("/api/course/course-cohorts/" + cohort.getId() + "/archive"));
    }

    private CohortStatus reloadStatus() {
        return courseCohortRepository.findById(cohort.getId()).orElseThrow().getStatus();
    }

    private Enrollment enroll(EnrollmentStatus status, String finalAcademicStatus) {
        UUID studentId = UUID.randomUUID();
        Enrollment enrollment = new Enrollment(
                cohort, studentId, Enrollment.TYPE_INVITATION_CODE, status, studentId);
        enrollment.setFinalAcademicStatus(finalAcademicStatus);
        return enrollmentRepository.save(enrollment);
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
