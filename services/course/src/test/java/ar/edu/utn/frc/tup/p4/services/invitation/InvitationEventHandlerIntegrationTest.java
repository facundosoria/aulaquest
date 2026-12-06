package ar.edu.utn.frc.tup.p4.services.invitation;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.entities.InvitationKind;
import ar.edu.utn.frc.tup.p4.entities.InvitationStatus;
import ar.edu.utn.frc.tup.p4.entities.StudentRoster;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.StudentEnrolled;
import ar.edu.utn.frc.tup.p4.events.MailEventPayloads.MailDeliveryResult;
import ar.edu.utn.frc.tup.p4.events.UserEventPayloads.ClassifiedEntry;
import ar.edu.utn.frc.tup.p4.events.UserEventPayloads.CohortInvitationProgress;
import ar.edu.utn.frc.tup.p4.events.UserEventPayloads.CohortInvitationsClassified;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProcessedInvitationEventRepository;
import ar.edu.utn.frc.tup.p4.repositories.StudentRosterRepository;
import ar.edu.utn.frc.tup.p4.services.enrollment.StudentEnrolledDispatcher;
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
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Applies the events of the other services to a real roster: once, in any order. */
@SpringBootTest
@RecordApplicationEvents
class InvitationEventHandlerIntegrationTest {

    private static final Instant SENT_AT = Instant.parse("2026-10-05T12:01:00Z");

    private static final Instant EXPIRES = Instant.parse("2026-10-08T12:00:00Z");

    @Autowired
    private InvitationEventHandler handler;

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
    private ProcessedInvitationEventRepository processedEvents;

    @Autowired
    private InvitationRetryService retryService;

    @Autowired
    private ApplicationEvents events;

    @MockitoBean
    private StudentEnrolledDispatcher dispatcher;

    private CourseCohort cohort;

    @BeforeEach
    void setUp() {
        cleanDatabase();
        cohort = cohort(CohortStatus.ACTIVE);
    }

    @AfterEach
    void tearDown() {
        cleanDatabase();
    }

    private void cleanDatabase() {
        processedEvents.deleteAll();
        enrollmentRepository.deleteAll();
        rosterRepository.deleteAll();
        cohortRepository.deleteAll();
        courseBaseRepository.deleteAll();
        institutionRepository.deleteAll();
    }

    private CourseCohort cohort(CohortStatus status) {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase base = courseBaseRepository.save(TestOrganization.courseBase(institution, "Programacion IV", "Desc"));
        CourseCohort created = new CourseCohort(base, LocalDate.of(2026, 4, 1), LocalDate.of(2026, 7, 31));
        created.setStatus(status);
        return cohortRepository.save(created);
    }

    private StudentRoster pendingEntry() {
        return rosterRepository.save(StudentRoster.builder()
                .courseCohort(cohort)
                .institutionalEmail("usuario25@example.com")
                .active(true)
                .invitationStatus(InvitationStatus.PENDING_SEND)
                .invitedAt(Instant.parse("2026-10-05T11:00:00Z"))
                .build());
    }

    private StudentRoster reload(StudentRoster row) {
        return rosterRepository.findById(row.getId()).orElseThrow();
    }

    private CohortInvitationsClassified classification(UUID cohortId, StudentRoster row, String kind) {
        return new CohortInvitationsClassified(UUID.randomUUID(), cohortId,
                List.of(new ClassifiedEntry(row.getId(), kind, null, EXPIRES, null)));
    }

    private CohortInvitationsClassified classification(StudentRoster row, Boolean mailQueued) {
        return new CohortInvitationsClassified(UUID.randomUUID(), cohort.getId(),
                List.of(new ClassifiedEntry(row.getId(), "NEW", null, EXPIRES, mailQueued)));
    }

    private MailDeliveryResult sent(StudentRoster row, String status) {
        return new MailDeliveryResult(UUID.randomUUID(), row.getId().toString(), row.getInstitutionalEmail(),
                status, null, SENT_AT);
    }

    private CohortInvitationProgress progress(StudentRoster row, String step, UUID userId) {
        return progress(row, step, userId, null);
    }

    private CohortInvitationProgress progress(StudentRoster row, String step, UUID userId, String studentNumber) {
        return new CohortInvitationProgress(row.getId(), cohort.getId(), step, userId, studentNumber,
                Instant.parse("2026-10-05T12:30:00Z"));
    }

    private Enrollment enrollmentOf(UUID studentId) {
        return enrollmentRepository
                .findByCourseCohortIdAndStudentIdAndActiveTrue(cohort.getId(), studentId).orElseThrow();
    }

    // --- classification ----------------------------------------------------

    @Test
    void queuesTheEntryWithItsKindAndTheRealExpiry() {
        StudentRoster row = pendingEntry();

        handler.classified(UUID.randomUUID(), classification(cohort.getId(), row, "NEW"));

        StudentRoster saved = reload(row);
        assertEquals(InvitationStatus.QUEUED, saved.getInvitationStatus());
        assertEquals(InvitationKind.NEW, saved.getInvitationKind());
        assertEquals(EXPIRES, saved.getLinkExpiresAt());
    }

    @Test
    void appliesARedeliveredEventOnlyOnce() {
        StudentRoster row = pendingEntry();
        UUID eventId = UUID.randomUUID();
        handler.classified(eventId, classification(cohort.getId(), row, "NEW"));
        long afterFirst = processedEvents.count();

        handler.classified(eventId, classification(cohort.getId(), row, "RESUME"));

        assertEquals(1, afterFirst);
        assertEquals(1, processedEvents.count());
        assertEquals(InvitationKind.NEW, reload(row).getInvitationKind());
    }

    @Test
    void ignoresAnEntryThatBelongsToAnotherCohort() {
        StudentRoster row = pendingEntry();

        handler.classified(UUID.randomUUID(), classification(UUID.randomUUID(), row, "NEW"));

        assertEquals(InvitationStatus.PENDING_SEND, reload(row).getInvitationStatus());
        assertEquals(0, processedEvents.count());
    }

    @Test
    void ignoresAnEntryThatNoLongerExists() {
        StudentRoster row = pendingEntry();
        row.setActive(false);
        rosterRepository.save(row);

        handler.classified(UUID.randomUUID(), classification(cohort.getId(), row, "NEW"));

        assertEquals(0, processedEvents.count());
    }

    @Test
    void marksASkippedEntryWithItsReason() {
        StudentRoster row = pendingEntry();
        CohortInvitationsClassified skipped = new CohortInvitationsClassified(UUID.randomUUID(), cohort.getId(),
                List.of(new ClassifiedEntry(row.getId(), "SKIPPED", "NOT_A_STUDENT", null, null)));

        handler.classified(UUID.randomUUID(), skipped);

        assertEquals(InvitationStatus.SKIPPED, reload(row).getInvitationStatus());
        assertEquals("NOT_A_STUDENT", reload(row).getSkipReason());
    }

    // --- classification that reused a live link ---------------------------

    private StudentRoster removedHolderOfTheLink(CourseCohort owner, InvitationStatus status, Instant sentAt) {
        return rosterRepository.save(StudentRoster.builder()
                .courseCohort(owner)
                .institutionalEmail("usuario25@example.com")
                .active(false)
                .invitationStatus(status)
                .invitedAt(Instant.parse("2026-10-05T10:00:00Z"))
                .linkExpiresAt(EXPIRES)
                .lastSentAt(sentAt)
                .build());
    }

    @Test
    void anEntryGivenTheLinkAlreadyMailedToAnEarlierEntryIsSentAtThatMoment() {
        removedHolderOfTheLink(cohort, InvitationStatus.SENT, SENT_AT);
        StudentRoster row = pendingEntry();

        handler.classified(UUID.randomUUID(), classification(cohort.getId(), row, "NEW"));

        StudentRoster saved = reload(row);
        assertEquals(InvitationStatus.SENT, saved.getInvitationStatus());
        assertEquals(SENT_AT, saved.getLastSentAt());
        assertEquals(EXPIRES, saved.getLinkExpiresAt());
        assertEquals(InvitationKind.NEW, saved.getInvitationKind());
    }

    @Test
    void anEntryGivenALinkNeverReportedAsMailedFailsAndCanBeResent() {
        removedHolderOfTheLink(cohort, InvitationStatus.QUEUED, null);
        StudentRoster row = pendingEntry();

        handler.classified(UUID.randomUUID(), classification(cohort.getId(), row, "NEW"));

        StudentRoster saved = reload(row);
        assertEquals(InvitationStatus.FAILED, saved.getInvitationStatus());
        assertEquals(InvitationTransitions.REUSED_LINK_REASON, saved.getBounceReason());
        assertNull(saved.getLastSentAt());
        assertTrue(InvitationPanelService.RESENDABLE.contains(saved.getInvitationStatus()));
    }

    @Test
    void anExpiryThatOnlyDiffersInStoredPrecisionIsTheSameLink() {
        removedHolderOfTheLink(cohort, InvitationStatus.QUEUED, null);
        StudentRoster row = pendingEntry();
        CohortInvitationsClassified answer = new CohortInvitationsClassified(UUID.randomUUID(), cohort.getId(),
                List.of(new ClassifiedEntry(row.getId(), "NEW", null, EXPIRES.plusNanos(400), null)));

        handler.classified(UUID.randomUUID(), answer);

        assertEquals(InvitationStatus.FAILED, reload(row).getInvitationStatus());
    }

    @Test
    void aNewLinkForTheSameEmailIsQueuedAsUsual() {
        StudentRoster earlier = removedHolderOfTheLink(cohort, InvitationStatus.SENT, SENT_AT);
        earlier.setLinkExpiresAt(EXPIRES.minusSeconds(3600));
        rosterRepository.save(earlier);
        StudentRoster row = pendingEntry();

        handler.classified(UUID.randomUUID(), classification(cohort.getId(), row, "NEW"));

        assertEquals(InvitationStatus.QUEUED, reload(row).getInvitationStatus());
        assertNull(reload(row).getLastSentAt());
    }

    @Test
    void theSameExpiryInAnotherCohortIsNotTheSameLink() {
        removedHolderOfTheLink(cohort(CohortStatus.ACTIVE), InvitationStatus.SENT, SENT_AT);
        StudentRoster row = pendingEntry();

        handler.classified(UUID.randomUUID(), classification(cohort.getId(), row, "NEW"));

        assertEquals(InvitationStatus.QUEUED, reload(row).getInvitationStatus());
    }

    @Test
    void aResendIsAlwaysQueuedBecauseTheUsersServiceMailsANewLink() {
        removedHolderOfTheLink(cohort, InvitationStatus.SENT, SENT_AT);
        StudentRoster row = pendingEntry();
        row.setLastBatchResend(true);
        rosterRepository.save(row);

        handler.classified(UUID.randomUUID(), classification(cohort.getId(), row, "NEW"));

        assertEquals(InvitationStatus.QUEUED, reload(row).getInvitationStatus());
    }

    @Test
    void theRetryJobNeverPublishesAgainAnEntryThatGotAReusedLink() {
        removedHolderOfTheLink(cohort, InvitationStatus.QUEUED, null);
        StudentRoster row = pendingEntry();
        row.setLastBatchId(UUID.randomUUID());
        row.setLastAttemptAt(Instant.parse("2026-10-05T11:00:00Z"));
        row.setSendAttempts(1);
        rosterRepository.save(row);
        handler.classified(UUID.randomUUID(), classification(cohort.getId(), row, "NEW"));

        assertEquals(0, retryService.retryStalled(Instant.parse("2026-10-06T11:00:00Z")));

        StudentRoster saved = reload(row);
        assertEquals(InvitationStatus.FAILED, saved.getInvitationStatus());
        assertEquals(1, saved.getSendAttempts());
        assertEquals(InvitationTransitions.REUSED_LINK_REASON, saved.getBounceReason());
    }

    @Test
    void anEntryTheUsersServiceSaysQueuedNoMailFailsEvenWithoutAHolder() {
        StudentRoster row = pendingEntry();

        handler.classified(UUID.randomUUID(), classification(row, false));

        StudentRoster saved = reload(row);
        assertEquals(InvitationStatus.FAILED, saved.getInvitationStatus());
        assertEquals(InvitationTransitions.REUSED_LINK_REASON, saved.getBounceReason());
        assertEquals(EXPIRES, saved.getLinkExpiresAt());
        assertNull(saved.getLastSentAt());
    }

    @Test
    void anEntryTheUsersServiceSaysQueuedNoMailIsSentWhenAHolderWasMailed() {
        removedHolderOfTheLink(cohort, InvitationStatus.SENT, SENT_AT);
        StudentRoster row = pendingEntry();

        handler.classified(UUID.randomUUID(), classification(row, false));

        StudentRoster saved = reload(row);
        assertEquals(InvitationStatus.SENT, saved.getInvitationStatus());
        assertEquals(SENT_AT, saved.getLastSentAt());
    }

    @Test
    void anEntryWithAQueuedMailStaysQueuedEvenIfAnotherEntryHasTheSameExpiry() {
        removedHolderOfTheLink(cohort, InvitationStatus.SENT, SENT_AT);
        StudentRoster row = pendingEntry();

        handler.classified(UUID.randomUUID(), classification(row, true));

        StudentRoster saved = reload(row);
        assertEquals(InvitationStatus.QUEUED, saved.getInvitationStatus());
        assertNull(saved.getLastSentAt());
        assertNull(saved.getBounceReason());
    }

    @Test
    void anEntryWithoutMailQueuedKeepsTheInferenceByExpiry() {
        removedHolderOfTheLink(cohort, InvitationStatus.SENT, SENT_AT);
        StudentRoster row = pendingEntry();
        handler.classified(UUID.randomUUID(), classification(row, null));
        assertEquals(InvitationStatus.SENT, reload(row).getInvitationStatus());

        StudentRoster alone = rosterRepository.save(StudentRoster.builder()
                .courseCohort(cohort)
                .institutionalEmail("usuario167@example.com")
                .active(true)
                .invitationStatus(InvitationStatus.PENDING_SEND)
                .invitedAt(Instant.parse("2026-10-05T11:00:00Z"))
                .build());
        handler.classified(UUID.randomUUID(), classification(alone, null));
        assertEquals(InvitationStatus.QUEUED, reload(alone).getInvitationStatus());
    }

    @Test
    void aRealSentReportOverridesTheFailureInferredFromMailQueuedFalse() {
        StudentRoster row = pendingEntry();
        handler.classified(UUID.randomUUID(), classification(row, false));

        handler.deliveryResult(UUID.randomUUID(), sent(row, "SENT"));

        StudentRoster saved = reload(row);
        assertEquals(InvitationStatus.SENT, saved.getInvitationStatus());
        assertNull(saved.getBounceReason());
    }

    @Test
    void theRetryJobNeverPublishesAgainAnEntryTheUsersServiceSaysGotNoMail() {
        StudentRoster row = pendingEntry();
        row.setLastBatchId(UUID.randomUUID());
        row.setLastAttemptAt(Instant.parse("2026-10-05T11:00:00Z"));
        row.setSendAttempts(1);
        rosterRepository.save(row);
        handler.classified(UUID.randomUUID(), classification(row, false));

        assertEquals(0, retryService.retryStalled(Instant.parse("2026-10-06T11:00:00Z")));

        assertEquals(InvitationStatus.FAILED, reload(row).getInvitationStatus());
    }

    // --- delivery results --------------------------------------------------

    @Test
    void marksTheEntrySentWhenNotificationsReportsIt() {
        StudentRoster row = pendingEntry();
        handler.classified(UUID.randomUUID(), classification(cohort.getId(), row, "NEW"));

        handler.deliveryResult(UUID.randomUUID(), sent(row, "SENT"));

        StudentRoster saved = reload(row);
        assertEquals(InvitationStatus.SENT, saved.getInvitationStatus());
        assertEquals(SENT_AT, saved.getLastSentAt());
    }

    @Test
    void recordsABounceWithItsReason() {
        StudentRoster row = pendingEntry();
        handler.deliveryResult(UUID.randomUUID(), sent(row, "SENT"));

        handler.deliveryResult(UUID.randomUUID(), new MailDeliveryResult(UUID.randomUUID(),
                row.getId().toString(), row.getInstitutionalEmail(), "BOUNCED", "no such mailbox", SENT_AT));

        StudentRoster saved = reload(row);
        assertEquals(InvitationStatus.BOUNCED, saved.getInvitationStatus());
        assertEquals("no such mailbox", saved.getBounceReason());
    }

    @Test
    void ignoresADeliveryResultWhoseCorrelationIsNotARosterEntry() {
        pendingEntry();

        handler.deliveryResult(UUID.randomUUID(), new MailDeliveryResult(UUID.randomUUID(), "not-a-uuid",
                "usuario168@example.com", "SENT", null, SENT_AT));

        assertEquals(0, processedEvents.count());
    }

    @Test
    void ignoresAStatusItDoesNotKnowAndKeepsTheEntryAsItWas() {
        StudentRoster row = pendingEntry();

        handler.deliveryResult(UUID.randomUUID(), sent(row, "DEFERRED"));

        assertEquals(InvitationStatus.PENDING_SEND, reload(row).getInvitationStatus());
    }

    // --- student progress --------------------------------------------------

    @Test
    void aLateSentResultDoesNotUndoARegistration() {
        StudentRoster row = pendingEntry();
        handler.progress(UUID.randomUUID(), progress(row, "REGISTERED", UUID.randomUUID()));

        handler.deliveryResult(UUID.randomUUID(), sent(row, "SENT"));

        assertEquals(InvitationStatus.REGISTERED, reload(row).getInvitationStatus());
        assertNotNull(reload(row).getRegisteredAt());
    }

    @Test
    void locksTheEntryWhenTheStudentRanOutOfAttempts() {
        StudentRoster row = pendingEntry();

        handler.progress(UUID.randomUUID(), progress(row, "LOCKED", UUID.randomUUID()));

        assertEquals(InvitationStatus.LOCKED, reload(row).getInvitationStatus());
    }

    @Test
    void ignoresAStepItDoesNotKnow() {
        StudentRoster row = pendingEntry();

        handler.progress(UUID.randomUUID(), progress(row, "DANCED", UUID.randomUUID()));

        assertEquals(InvitationStatus.PENDING_SEND, reload(row).getInvitationStatus());
        assertEquals(0, processedEvents.count());
    }

    // --- redeeming the invitation -------------------------------------------

    @Test
    void enrollsTheStudentThatRedeemedAsValidatedByRosterMatchWithoutStudentNumber() {
        StudentRoster row = pendingEntry();
        UUID studentId = UUID.randomUUID();

        handler.progress(UUID.randomUUID(), progress(row, "REDEEMED", studentId));

        Enrollment enrollment = enrollmentRepository
                .findByCourseCohortIdAndStudentIdAndActiveTrue(cohort.getId(), studentId).orElseThrow();
        assertEquals(EnrollmentStatus.VALIDATED, enrollment.getStatus());
        assertEquals("ROSTER_MATCH", enrollment.getEnrollmentType());
        assertNull(enrollment.getStudentNumber());
        assertEquals("usuario25@example.com", enrollment.getInstitutionalEmail());
        StudentRoster saved = reload(row);
        assertEquals(InvitationStatus.ENROLLED, saved.getInvitationStatus());
        assertEquals(studentId, saved.getStudentId());
        List<StudentEnrolled> announced = events.stream(StudentEnrolled.class).toList();
        assertEquals(1, announced.size());
        assertEquals("ROSTER_MATCH", announced.get(0).validationType());
        assertEquals(studentId, announced.get(0).studentId());
    }

    @Test
    void keepsTheLegajoTheAccountReportedWhenTheRosterHasNone() {
        StudentRoster row = pendingEntry();
        UUID studentId = UUID.randomUUID();

        handler.progress(UUID.randomUUID(), progress(row, "REDEEMED", studentId, " L-12345 "));

        assertEquals("L-12345", enrollmentOf(studentId).getStudentNumber());
    }

    @Test
    void prefersTheLegajoOfTheRosterOverTheOneOfTheAccount() {
        StudentRoster row = pendingEntry();
        row.setStudentNumber("R-100");
        rosterRepository.save(row);
        UUID studentId = UUID.randomUUID();

        handler.progress(UUID.randomUUID(), progress(row, "REDEEMED", studentId, "L-12345"));

        assertEquals("R-100", enrollmentOf(studentId).getStudentNumber());
    }

    @Test
    void ignoresALegajoLongerThanTheColumn() {
        StudentRoster row = pendingEntry();
        UUID studentId = UUID.randomUUID();
        String tooLong = "9".repeat(Enrollment.MAX_STUDENT_NUMBER_LENGTH + 1);

        handler.progress(UUID.randomUUID(), progress(row, "REDEEMED", studentId, tooLong));

        assertNull(enrollmentOf(studentId).getStudentNumber());
    }

    @Test
    void completesTheLegajoOfAnEnrollmentThatHadNone() {
        StudentRoster row = pendingEntry();
        UUID studentId = UUID.randomUUID();
        handler.progress(UUID.randomUUID(), progress(row, "REDEEMED", studentId));

        handler.progress(UUID.randomUUID(), progress(row, "REDEEMED", studentId, "L-12345"));

        assertEquals("L-12345", enrollmentOf(studentId).getStudentNumber());
        assertEquals(1, enrollmentRepository.findAll().size());
    }

    @Test
    void neverReplacesTheLegajoAnEnrollmentAlreadyHas() {
        StudentRoster row = pendingEntry();
        UUID studentId = UUID.randomUUID();
        handler.progress(UUID.randomUUID(), progress(row, "REDEEMED", studentId, "L-1"));

        handler.progress(UUID.randomUUID(), progress(row, "REDEEMED", studentId, "L-2"));

        assertEquals("L-1", enrollmentOf(studentId).getStudentNumber());
    }

    @Test
    void redeemingTwiceKeepsOneEnrollmentAndAnnouncesItAgain() {
        StudentRoster row = pendingEntry();
        UUID studentId = UUID.randomUUID();
        handler.progress(UUID.randomUUID(), progress(row, "REDEEMED", studentId));

        handler.progress(UUID.randomUUID(), progress(row, "REDEEMED", studentId));

        assertEquals(1, enrollmentRepository.findAll().size());
        assertEquals(2, events.stream(StudentEnrolled.class).count());
        assertEquals(InvitationStatus.ENROLLED, reload(row).getInvitationStatus());
    }

    @Test
    void doesNotEnrollWhenTheEntryBelongsToAnotherStudent() {
        StudentRoster row = pendingEntry();
        row.setStudentId(UUID.randomUUID());
        rosterRepository.save(row);

        handler.progress(UUID.randomUUID(), progress(row, "REDEEMED", UUID.randomUUID()));

        assertTrue(enrollmentRepository.findAll().isEmpty());
        assertEquals(InvitationStatus.PENDING_SEND, reload(row).getInvitationStatus());
    }

    @Test
    void leavesAPendingEnrollmentAsItIs() {
        StudentRoster row = pendingEntry();
        UUID studentId = UUID.randomUUID();
        enrollmentRepository.save(Enrollment.createPendingException(cohort, studentId, "123"));

        handler.progress(UUID.randomUUID(), progress(row, "REDEEMED", studentId));

        Enrollment enrollment = enrollmentRepository.findAll().get(0);
        assertEquals(EnrollmentStatus.PENDING, enrollment.getStatus());
        assertEquals(0, events.stream(StudentEnrolled.class).count());
    }

    @Test
    void failsWhenTheCohortIsNotActiveSoTheEventEndsInTheDeadLetterTopic() {
        CourseCohort archived = cohort(CohortStatus.ARCHIVED);
        StudentRoster row = rosterRepository.save(StudentRoster.builder()
                .courseCohort(archived).institutionalEmail("usuario25@example.com").active(true).build());
        CohortInvitationProgress redeemed = new CohortInvitationProgress(row.getId(), archived.getId(),
                "REDEEMED", UUID.randomUUID(), null, Instant.now());

        assertThrows(IllegalStateException.class, () -> handler.progress(UUID.randomUUID(), redeemed));

        assertTrue(enrollmentRepository.findAll().isEmpty());
        assertEquals(0, processedEvents.count());
    }
}
