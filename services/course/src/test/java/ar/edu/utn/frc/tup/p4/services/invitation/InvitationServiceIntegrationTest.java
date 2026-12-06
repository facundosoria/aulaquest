package ar.edu.utn.frc.tup.p4.services.invitation;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.entities.InvitationStatus;
import ar.edu.utn.frc.tup.p4.entities.StudentRoster;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CohortInvitationsRequested;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseSectionRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs the invitation batches against the real database schema: how a roster
 * becomes batches, who is left out, and how the retry job claims what stalled.
 * The dispatcher is replaced so no test talks to a broker.
 */
@SpringBootTest
@RecordApplicationEvents
class InvitationServiceIntegrationTest {

    private static final String NOW_TEXT = "2026-10-05T12:00:00Z";

    @Autowired
    private InvitationService invitationService;

    @Autowired
    private InvitationRetryService retryService;

    @Autowired
    private StudentRosterRepository rosterRepository;

    @Autowired
    private CourseCohortRepository cohortRepository;

    @Autowired
    private CourseBaseRepository courseBaseRepository;

    @Autowired
    private InstitutionRepository institutionRepository;

    @Autowired
    private EnrollmentRepository enrollmentRepository;

    @Autowired
    private CourseContentRepository contentRepository;

    @Autowired
    private CourseSectionRepository sectionRepository;

    @Autowired
    private ApplicationEvents events;

    @MockitoBean
    private CohortInvitationsDispatcher dispatcher;

    @BeforeEach
    void setUp() {
        cleanDatabase();
    }

    @AfterEach
    void tearDown() {
        cleanDatabase();
    }

    private void cleanDatabase() {
        // Another non-transactional suite shares this H2 and leaves content/sections behind.
        contentRepository.deleteAll();
        sectionRepository.deleteAll();
        enrollmentRepository.deleteAll();
        rosterRepository.deleteAll();
        cohortRepository.deleteAll();
        courseBaseRepository.deleteAll();
        institutionRepository.deleteAll();
    }

    private CourseCohort cohort(CohortStatus status, Map<String, Object> settings) {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase base = courseBaseRepository.save(TestOrganization.courseBase(institution, "Programacion IV", "Desc"));
        CourseCohort cohort = new CourseCohort(base, LocalDate.of(2026, 4, 1), LocalDate.of(2026, 7, 31));
        cohort.setStatus(status);
        cohort.setSettings(settings);
        return cohortRepository.save(cohort);
    }

    private List<StudentRoster> roster(CourseCohort cohort, int count) {
        List<StudentRoster> rows = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            rows.add(StudentRoster.builder()
                    .courseCohort(cohort)
                    .institutionalEmail("alumno" + index + "@frc.utn.edu.ar")
                    .active(true)
                    .build());
        }
        return rosterRepository.saveAll(rows);
    }

    private List<CohortInvitationsRequested> requests() {
        return events.stream(CohortInvitationsRequested.class).toList();
    }

    private StudentRoster reload(StudentRoster row) {
        return rosterRepository.findById(row.getId()).orElseThrow();
    }

    // --- sending ------------------------------------------------------------

    @Test
    void invitesTheWholeRosterOfAnActiveCohortInBatchesOfTwoHundred() {
        CourseCohort cohort = cohort(CohortStatus.ACTIVE, Map.of());
        List<StudentRoster> rows = roster(cohort, 350);

        int invited = invitationService.inviteNotInvited(cohort.getId());

        assertEquals(350, invited);
        List<CohortInvitationsRequested> sent = requests();
        assertEquals(2, sent.size());
        assertEquals(List.of(200, 150), sent.stream().map(request -> request.entries().size()).sorted(
                (first, second) -> second - first).toList());
        Set<UUID> invitedIds = sent.stream().flatMap(request -> request.entries().stream())
                .map(entry -> entry.rosterEntryId()).collect(Collectors.toSet());
        assertEquals(350, invitedIds.size());
        assertEquals(rows.stream().map(StudentRoster::getId).collect(Collectors.toSet()), invitedIds);
        for (CohortInvitationsRequested request : sent) {
            assertEquals(cohort.getId(), request.courseCohortId());
            assertEquals("Programacion IV", request.courseName());
            assertEquals(72L * 3600, request.linkTtlSeconds());
            assertFalse(request.resend());
        }
    }

    @Test
    void marksEachInvitedEntryPendingWithItsBatchAndFirstAttempt() {
        CourseCohort cohort = cohort(CohortStatus.ACTIVE, Map.of());
        StudentRoster row = roster(cohort, 1).get(0);

        invitationService.inviteNotInvited(cohort.getId());

        StudentRoster saved = reload(row);
        assertEquals(InvitationStatus.PENDING_SEND, saved.getInvitationStatus());
        assertEquals(requests().get(0).batchId(), saved.getLastBatchId());
        assertEquals(1, saved.getSendAttempts());
        assertNotNull(saved.getInvitedAt());
        assertNotNull(saved.getLastAttemptAt());
        assertFalse(saved.isLastBatchResend());
    }

    @Test
    void usesTheDisplayNameAndTheTtlOfTheCohortSettings() {
        CourseCohort cohort = cohort(CohortStatus.ACTIVE,
                Map.of("displayName", "Algoritmos", "invitationLinkTtlHours", 24));
        roster(cohort, 1);

        invitationService.inviteNotInvited(cohort.getId());

        assertEquals("Algoritmos", requests().get(0).courseName());
        assertEquals(24L * 3600, requests().get(0).linkTtlSeconds());
    }

    @Test
    void leavesOutAStudentAlreadyEnrolledMarkingTheEntryEnrolled() {
        CourseCohort cohort = cohort(CohortStatus.ACTIVE, Map.of());
        List<StudentRoster> rows = roster(cohort, 2);
        UUID studentId = UUID.randomUUID();
        StudentRoster enrolled = rows.get(0);
        enrolled.setStudentId(studentId);
        rosterRepository.save(enrolled);
        enrollmentRepository.save(Enrollment.createFromRoster(cohort, studentId, null));

        int invited = invitationService.inviteNotInvited(cohort.getId());

        assertEquals(1, invited);
        assertEquals(InvitationStatus.ENROLLED, reload(enrolled).getInvitationStatus());
        assertEquals(rows.get(1).getId(), requests().get(0).entries().get(0).rosterEntryId());
        assertEquals(1, requests().get(0).entries().size());
    }

    @Test
    void doesNotInviteTheEntriesLoadedIntoADraftCohort() {
        CourseCohort cohort = cohort(CohortStatus.DRAFT, Map.of());
        List<StudentRoster> rows = roster(cohort, 2);

        int invited = invitationService.inviteLoaded(cohort.getId(), rows);

        assertEquals(0, invited);
        assertTrue(requests().isEmpty());
        assertEquals(InvitationStatus.NOT_INVITED, reload(rows.get(0)).getInvitationStatus());
    }

    @Test
    void invitesAtOnceTheEntriesLoadedIntoAnActiveCohortWithoutTouchingTheOthers() {
        CourseCohort cohort = cohort(CohortStatus.ACTIVE, Map.of());
        List<StudentRoster> old = roster(cohort, 2);
        List<StudentRoster> loaded = rosterRepository.saveAll(List.of(StudentRoster.builder()
                .courseCohort(cohort).institutionalEmail("usuario169@example.com").active(true).build()));

        int invited = invitationService.inviteLoaded(cohort.getId(), loaded);

        assertEquals(1, invited);
        assertEquals(InvitationStatus.PENDING_SEND, reload(loaded.get(0)).getInvitationStatus());
        assertEquals(InvitationStatus.NOT_INVITED, reload(old.get(0)).getInvitationStatus());
    }

    @Test
    void refusesToInviteACohortThatIsNotActive() {
        CourseCohort cohort = cohort(CohortStatus.DRAFT, Map.of());
        roster(cohort, 1);

        assertThrows(IllegalStateException.class, () -> invitationService.inviteNotInvited(cohort.getId()));
    }

    // --- retry --------------------------------------------------------------

    private StudentRoster stalled(CourseCohort cohort, UUID batchId, int attempts, Instant lastAttempt,
                                  boolean resend, String email) {
        return rosterRepository.save(StudentRoster.builder()
                .courseCohort(cohort)
                .institutionalEmail(email)
                .active(true)
                .invitationStatus(InvitationStatus.PENDING_SEND)
                .lastBatchId(batchId)
                .lastBatchResend(resend)
                .sendAttempts(attempts)
                .invitedAt(lastAttempt)
                .lastAttemptAt(lastAttempt)
                .build());
    }

    @Test
    void publishesAgainTheSameBatchOnceItWaitedLongEnough() {
        CourseCohort cohort = cohort(CohortStatus.ACTIVE, Map.of());
        UUID batchId = UUID.randomUUID();
        Instant now = Instant.parse(NOW_TEXT);
        StudentRoster first = stalled(cohort, batchId, 1, now.minusSeconds(6 * 60), false, "usuario94@example.com");
        StudentRoster second = stalled(cohort, batchId, 1, now.minusSeconds(6 * 60), false, "usuario95@example.com");

        int republished = retryService.retryStalled(now);

        assertEquals(2, republished);
        assertEquals(1, requests().size());
        CohortInvitationsRequested request = requests().get(0);
        assertEquals(batchId, request.batchId());
        assertFalse(request.resend());
        assertEquals(Set.of(first.getId(), second.getId()), request.entries().stream()
                .map(entry -> entry.rosterEntryId()).collect(Collectors.toSet()));
        assertEquals(2, reload(first).getSendAttempts());
        assertEquals(InvitationStatus.PENDING_SEND, reload(first).getInvitationStatus());
    }

    @Test
    void keepsTheResendFlagOfTheOriginalBatchWhenItRetries() {
        CourseCohort cohort = cohort(CohortStatus.ACTIVE, Map.of());
        Instant now = Instant.parse(NOW_TEXT);
        stalled(cohort, UUID.randomUUID(), 1, now.minusSeconds(10 * 60), true, "usuario94@example.com");

        retryService.retryStalled(now);

        assertTrue(requests().get(0).resend());
    }

    @Test
    void doesNotRetryABatchThatIsStillWithinTheWaitingTime() {
        CourseCohort cohort = cohort(CohortStatus.ACTIVE, Map.of());
        Instant now = Instant.parse(NOW_TEXT);
        StudentRoster fresh = stalled(cohort, UUID.randomUUID(), 1, now.minusSeconds(60), false, "usuario94@example.com");

        assertEquals(0, retryService.retryStalled(now));

        assertTrue(requests().isEmpty());
        assertEquals(1, reload(fresh).getSendAttempts());
    }

    @Test
    void doesNotRetryEntriesTheUsersServiceAlreadyAnswered() {
        CourseCohort cohort = cohort(CohortStatus.ACTIVE, Map.of());
        Instant now = Instant.parse(NOW_TEXT);
        StudentRoster answered = stalled(cohort, UUID.randomUUID(), 1, now.minusSeconds(10 * 60), false,
                "usuario94@example.com");
        answered.setInvitationStatus(InvitationStatus.QUEUED);
        rosterRepository.save(answered);

        assertEquals(0, retryService.retryStalled(now));

        assertTrue(requests().isEmpty());
    }

    @Test
    void aSecondRunRightAfterFindsNothingLeftToRetry() {
        CourseCohort cohort = cohort(CohortStatus.ACTIVE, Map.of());
        Instant now = Instant.parse(NOW_TEXT);
        stalled(cohort, UUID.randomUUID(), 1, now.minusSeconds(10 * 60), false, "usuario94@example.com");

        assertEquals(1, retryService.retryStalled(now));
        assertEquals(0, retryService.retryStalled(now.plusSeconds(1)));

        assertEquals(1, requests().size());
    }

    @Test
    void givesUpAnEntryThatRanOutOfAttemptsShowingWhy() {
        CourseCohort cohort = cohort(CohortStatus.ACTIVE, Map.of());
        Instant now = Instant.parse(NOW_TEXT);
        StudentRoster exhausted = stalled(cohort, UUID.randomUUID(), 5, now.minusSeconds(10 * 60), false,
                "usuario94@example.com");

        retryService.retryStalled(now);

        StudentRoster saved = reload(exhausted);
        assertEquals(InvitationStatus.FAILED, saved.getInvitationStatus());
        assertEquals(InvitationRetryService.NOT_PUBLISHED_REASON, saved.getBounceReason());
        assertNotNull(saved.getBouncedAt());
        assertTrue(requests().isEmpty());
    }

    @Test
    void neverTouchesAnInactiveEntry() {
        CourseCohort cohort = cohort(CohortStatus.ACTIVE, Map.of());
        Instant now = Instant.parse(NOW_TEXT);
        StudentRoster removed = stalled(cohort, UUID.randomUUID(), 5, now.minusSeconds(10 * 60), false,
                "usuario94@example.com");
        removed.setActive(false);
        rosterRepository.save(removed);

        retryService.retryStalled(now);

        assertEquals(InvitationStatus.PENDING_SEND, reload(removed).getInvitationStatus());
        assertNull(reload(removed).getBounceReason());
        assertTrue(requests().isEmpty());
    }
}
