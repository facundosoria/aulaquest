package ar.edu.utn.frc.tup.p4.services.invitation;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.clients.UsersProfileClient;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.entities.InvitationStatus;
import ar.edu.utn.frc.tup.p4.entities.StudentRoster;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import ar.edu.utn.frc.tup.p4.repositories.StudentRosterRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The daily alert to the professors, against the real roster: who is told, once, and never lost. */
@SpringBootTest(properties = "app.invitations.panel-url=https://front.test/cursos/{courseCohortId}/invitaciones")
@RecordApplicationEvents
class InvitationAlertServiceIntegrationTest {

    private static final Instant NOW = Instant.parse("2026-10-12T09:00:00Z");

    @Autowired
    private InvitationAlertService alertService;

    @Autowired
    private StudentRosterRepository rosterRepository;

    @Autowired
    private CourseCohortRepository cohortRepository;

    @Autowired
    private CourseBaseRepository courseBaseRepository;

    @Autowired
    private InstitutionRepository institutionRepository;

    @Autowired
    private CourseCohortProfessorRepository professorRepository;

    @Autowired
    private ApplicationEvents events;

    @MockitoBean
    private UsersProfileClient profileClient;

    @MockitoBean
    private InvitationAlertDispatcher dispatcher;

    private final UUID professorId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        cleanDatabase();
    }

    @AfterEach
    void tearDown() {
        cleanDatabase();
    }

    private void cleanDatabase() {
        rosterRepository.deleteAll();
        professorRepository.deleteAll();
        cohortRepository.deleteAll();
        courseBaseRepository.deleteAll();
        institutionRepository.deleteAll();
    }

    private CourseCohort cohort(CohortStatus status, Map<String, Object> settings) {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase base = courseBaseRepository.save(TestOrganization.courseBase(institution, "Programacion IV", "Desc"));
        CourseCohort created = new CourseCohort(base, LocalDate.of(2026, 4, 1), LocalDate.of(2026, 7, 31));
        created.setStatus(status);
        created.setSettings(settings);
        return cohortRepository.save(created);
    }

    private void assign(CourseCohort cohort, UUID id, CohortProfessorRole role) {
        professorRepository.save(new CourseCohortProfessor(cohort, id, role));
    }

    private StudentRoster entry(CourseCohort cohort, String email, InvitationStatus status, int daysAgo) {
        return rosterRepository.save(StudentRoster.builder()
                .courseCohort(cohort)
                .institutionalEmail(email)
                .invitationStatus(status)
                .invitedAt(NOW.minus(daysAgo, ChronoUnit.DAYS))
                .lastSentAt(NOW.minus(daysAgo, ChronoUnit.DAYS))
                .active(true)
                .build());
    }

    private StudentRoster reload(StudentRoster row) {
        return rosterRepository.findById(row.getId()).orElseThrow();
    }

    private List<InvitationAlert> alerts() {
        return events.stream(InvitationAlert.class).toList();
    }

    private void emailOf(UUID id, String email) {
        when(profileClient.fetchEmail(eq(id.toString()), any(UUID.class))).thenReturn(Optional.of(email));
    }

    @Test
    void sendsOneDigestToTheProfessorWithTheCountAndTheLinkToThePanel() {
        CourseCohort cohort = cohort(CohortStatus.ACTIVE, Map.of());
        assign(cohort, professorId, CohortProfessorRole.PROFESSOR);
        emailOf(professorId, "usuario157@example.com");
        entry(cohort, "a@test.com", InvitationStatus.SENT, 8);
        entry(cohort, "b@test.com", InvitationStatus.QUEUED, 9);
        entry(cohort, "c@test.com", InvitationStatus.REGISTERED, 10);

        int sent = alertService.alertUnfinished(NOW);

        assertEquals(1, sent);
        assertEquals(1, alerts().size());
        InvitationAlert alert = alerts().get(0);
        assertEquals(professorId, alert.professorId());
        assertEquals("usuario157@example.com", alert.mail().to());
        assertEquals("3", alert.mail().variables().get("cantidad"));
        assertEquals("Programacion IV", alert.mail().variables().get("materia"));
        assertEquals("https://front.test/cursos/" + cohort.getId() + "/invitaciones",
                alert.mail().variables().get("enlace_panel"));
        assertEquals(cohort.getId().toString(), alert.mail().correlationId());
    }

    @Test
    void marksTheAlertedEntriesSoNobodyIsToldTwice() {
        CourseCohort cohort = cohort(CohortStatus.ACTIVE, Map.of());
        assign(cohort, professorId, CohortProfessorRole.PROFESSOR);
        emailOf(professorId, "usuario157@example.com");
        StudentRoster stalled = entry(cohort, "a@test.com", InvitationStatus.SENT, 8);

        alertService.alertUnfinished(NOW);
        int second = alertService.alertUnfinished(NOW.plusSeconds(60));

        assertNotNull(reload(stalled).getAlertedAt());
        assertEquals(0, second);
        assertEquals(1, alerts().size());
    }

    @Test
    void leavesOutWhoIsNotLateWhoAlreadyFailedAndWhoAlreadyEnrolled() {
        CourseCohort cohort = cohort(CohortStatus.ACTIVE, Map.of());
        assign(cohort, professorId, CohortProfessorRole.PROFESSOR);
        emailOf(professorId, "usuario157@example.com");
        StudentRoster recent = entry(cohort, "recent@test.com", InvitationStatus.SENT, 2);
        StudentRoster failed = entry(cohort, "failed@test.com", InvitationStatus.FAILED, 20);
        StudentRoster enrolled = entry(cohort, "done@test.com", InvitationStatus.ENROLLED, 20);
        entry(cohort, "late@test.com", InvitationStatus.SENT, 8);

        alertService.alertUnfinished(NOW);

        assertEquals("1", alerts().get(0).mail().variables().get("cantidad"));
        assertNull(reload(recent).getAlertedAt());
        assertNull(reload(failed).getAlertedAt());
        assertNull(reload(enrolled).getAlertedAt());
    }

    @Test
    void usesTheAlertDaysOfTheCohort() {
        CourseCohort cohort = cohort(CohortStatus.ACTIVE, Map.of("registrationAlertDays", 2));
        assign(cohort, professorId, CohortProfessorRole.GESTOR);
        emailOf(professorId, "usuario157@example.com");
        entry(cohort, "a@test.com", InvitationStatus.SENT, 3);

        assertEquals(1, alertService.alertUnfinished(NOW));
    }

    @Test
    void doesNotAlertTheReadOnlyProfessors() {
        CourseCohort cohort = cohort(CohortStatus.ACTIVE, Map.of());
        UUID readOnly = UUID.randomUUID();
        assign(cohort, professorId, CohortProfessorRole.PROFESSOR);
        assign(cohort, readOnly, CohortProfessorRole.PROFESSOR_READ_ONLY);
        emailOf(professorId, "usuario157@example.com");
        entry(cohort, "a@test.com", InvitationStatus.SENT, 8);

        alertService.alertUnfinished(NOW);

        verify(profileClient, never()).fetchEmail(eq(readOnly.toString()), any(UUID.class));
        assertEquals(1, alerts().size());
    }

    @Test
    void alertsEveryProfessorThatCanWrite() {
        CourseCohort cohort = cohort(CohortStatus.ACTIVE, Map.of());
        UUID second = UUID.randomUUID();
        assign(cohort, professorId, CohortProfessorRole.PROFESSOR);
        assign(cohort, second, CohortProfessorRole.GESTOR);
        emailOf(professorId, "usuario165@example.com");
        emailOf(second, "usuario166@example.com");
        entry(cohort, "a@test.com", InvitationStatus.SENT, 8);

        assertEquals(2, alertService.alertUnfinished(NOW));

        assertEquals(2, alerts().size());
    }

    @Test
    void doesNotMarkAnythingAlertedWhenNoProfessorEmailIsAvailable() {
        CourseCohort cohort = cohort(CohortStatus.ACTIVE, Map.of());
        assign(cohort, professorId, CohortProfessorRole.PROFESSOR);
        when(profileClient.fetchEmail(anyString(), any(UUID.class))).thenReturn(Optional.empty());
        StudentRoster stalled = entry(cohort, "a@test.com", InvitationStatus.SENT, 8);

        int sent = alertService.alertUnfinished(NOW);

        assertEquals(0, sent);
        assertNull(reload(stalled).getAlertedAt());
        assertTrue(alerts().isEmpty());
    }

    @Test
    void keepsAlertingTheOtherProfessorsWhenReadingOneEmailFails() {
        CourseCohort cohort = cohort(CohortStatus.ACTIVE, Map.of());
        UUID broken = UUID.randomUUID();
        assign(cohort, broken, CohortProfessorRole.PROFESSOR);
        assign(cohort, professorId, CohortProfessorRole.GESTOR);
        when(profileClient.fetchEmail(eq(broken.toString()), any(UUID.class)))
                .thenThrow(new IllegalStateException("users caido"));
        emailOf(professorId, "usuario157@example.com");
        entry(cohort, "a@test.com", InvitationStatus.SENT, 8);

        assertEquals(1, alertService.alertUnfinished(NOW));
    }

    @Test
    void ignoresACohortThatIsNotActive() {
        CourseCohort cohort = cohort(CohortStatus.ARCHIVED, Map.of());
        assign(cohort, professorId, CohortProfessorRole.PROFESSOR);
        emailOf(professorId, "usuario157@example.com");
        StudentRoster stalled = entry(cohort, "a@test.com", InvitationStatus.SENT, 30);

        assertEquals(0, alertService.alertUnfinished(NOW));

        assertNull(reload(stalled).getAlertedAt());
    }

    @Test
    void countsFromTheInvitationWhenNoMailWasEverReportedAsSent() {
        CourseCohort cohort = cohort(CohortStatus.ACTIVE, Map.of());
        assign(cohort, professorId, CohortProfessorRole.PROFESSOR);
        emailOf(professorId, "usuario157@example.com");
        Consumer<StudentRoster> withoutSentDate = row -> row.setLastSentAt(null);
        StudentRoster silent = entry(cohort, "a@test.com", InvitationStatus.QUEUED, 9);
        withoutSentDate.accept(silent);
        rosterRepository.save(silent);

        assertEquals(1, alertService.alertUnfinished(NOW));
    }
}
