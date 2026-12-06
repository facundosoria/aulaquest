package ar.edu.utn.frc.tup.p4.listeners;

import ar.edu.utn.frc.tup.p4.dtos.events.CourseCohortArchivedDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.StudentUnenrolledDto;
import ar.edu.utn.frc.tup.p4.exceptions.MalformedEventException;
import ar.edu.utn.frc.tup.p4.exceptions.MissingOrganizationEventException;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.GoalRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionArchiveService;
import ar.edu.utn.frc.tup.p4.services.AuctionUnenrollmentService;
import ar.edu.utn.frc.tup.p4.services.GoalClosureService;
import ar.edu.utn.frc.tup.p4.services.ProcessedEventService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_B;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link CoursesEventHandler} (US-9476 T02, DEC-029 D24; organization, identity adoption B3).
 */
@ExtendWith(MockitoExtension.class)
class CoursesEventHandlerTest {

    private static final String PRODUCER = "course-service";
    private static final UUID EVENT_ID = UUID.fromString("6f1c2b9e-3d4a-4b8e-9f00-1a2b3c4d5e6f");
    private static final UUID COHORT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID BASE_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final Instant ARCHIVED_AT = Instant.parse("2026-10-17T12:00:00Z");
    private static final String COURSE_ID = COHORT_ID.toString();
    private static final String TYPE = CoursesEventHandler.EVENT_TYPE_COURSE_COHORT_ARCHIVED;
    private static final String UNENROLLED_TYPE = CoursesEventHandler.EVENT_TYPE_STUDENT_UNENROLLED;
    private static final UUID ENROLLMENT_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID STUDENT_ID = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final UUID ACTOR_ID = UUID.fromString("55555555-5555-5555-5555-555555555555");
    private static final Instant UNENROLLED_AT = Instant.parse("2026-10-22T03:00:00Z");

    @Mock
    private ProcessedEventService processedEventService;

    @Mock
    private GoalClosureService goalClosureService;

    @Mock
    private AuctionArchiveService auctionArchiveService;

    @Mock
    private GoalRepository goalRepository;

    @Mock
    private AuctionRepository auctionRepository;

    @Mock
    private AuctionUnenrollmentService auctionUnenrollmentService;

    @Mock
    private PlatformTransactionManager transactionManager;

    private TransactionTemplate transactionTemplate;

    private CoursesEventHandler handler;

    @BeforeEach
    void setUp() {
        lenient().when(transactionManager.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(mock(TransactionStatus.class));
        transactionTemplate = new TransactionTemplate(transactionManager);
        handler = handler();
    }

    private CoursesEventHandler handler() {
        return new CoursesEventHandler(processedEventService, transactionTemplate, goalClosureService,
                auctionArchiveService, goalRepository, auctionRepository, auctionUnenrollmentService);
    }

    private static CourseCohortArchivedDto payload() {
        return new CourseCohortArchivedDto(COHORT_ID, BASE_ID, ARCHIVED_AT);
    }

    private static EventEnvelope<CourseCohortArchivedDto> eventWithoutOrganization() {
        return new EventEnvelope<>(EVENT_ID, TYPE, 1, Instant.now(), PRODUCER, payload());
    }

    private void goalsOf(UUID... organizations) {
        when(goalRepository.findOrganizationIdsByCourseId(COURSE_ID)).thenReturn(List.of(organizations));
    }

    private void openAuctionsOf(UUID... organizations) {
        when(auctionRepository.findOrganizationIdsByCourseId(COURSE_ID)).thenReturn(List.of(organizations));
    }

    @Test
    @DisplayName("consumes: returns true only for COURSE_COHORT_ARCHIVED and STUDENT_UNENROLLED")
    void consumes_onlyCourseCohortArchivedAndStudentUnenrolled() {
        assertThat(CoursesEventHandler.consumes("COURSE_COHORT_ARCHIVED")).isTrue();
        assertThat(CoursesEventHandler.consumes("STUDENT_UNENROLLED")).isTrue();
        assertThat(CoursesEventHandler.consumes("STUDENT_ENROLLED")).isFalse();
        assertThat(CoursesEventHandler.consumes("COURSE_CREATED")).isFalse();
        assertThat(CoursesEventHandler.consumes("COURSE_UPDATED")).isFalse();
        assertThat(CoursesEventHandler.consumes("HOLD_CREATED")).isFalse();
        assertThat(CoursesEventHandler.consumes(null)).isFalse();
    }

    @Test
    @DisplayName("handle: null envelope is ignored without interaction")
    void handle_nullEnvelope_ignored() {
        handler.handle(null);
        verifyNoInteractions(processedEventService);
    }

    @Test
    @DisplayName("handle: unhandled event type is ignored with debug log")
    void handle_unhandledEventType_ignored() {
        EventEnvelope<CourseCohortArchivedDto> envelope = EventEnvelope.of("SOME_OTHER_EVENT", PRODUCER, payload());

        handler.handle(envelope);

        verifyNoInteractions(processedEventService);
    }

    @Test
    @DisplayName("handle: throws MalformedEventException when payload is null")
    void handle_nullPayload_throwsMalformedEventException() {
        EventEnvelope<CourseCohortArchivedDto> envelope = EventEnvelope.of(TYPE, PRODUCER, null);

        assertThatThrownBy(() -> handler.handle(envelope))
                .isInstanceOf(MalformedEventException.class)
                .hasMessageContaining("missing required fields");
        verifyNoInteractions(processedEventService);
    }

    @Test
    @DisplayName("handle: throws MalformedEventException when courseCohortId is null")
    void handle_nullCourseCohortId_throwsMalformedEventException() {
        EventEnvelope<CourseCohortArchivedDto> envelope = EventEnvelope.of(
                TYPE, PRODUCER, new CourseCohortArchivedDto(null, BASE_ID, ARCHIVED_AT));

        assertThatThrownBy(() -> handler.handle(envelope))
                .isInstanceOf(MalformedEventException.class)
                .hasMessageContaining("missing required fields");
        verifyNoInteractions(processedEventService);
    }

    @Test
    @DisplayName("handle: throws MalformedEventException when archivedAt is null")
    void handle_nullArchivedAt_throwsMalformedEventException() {
        EventEnvelope<CourseCohortArchivedDto> envelope = EventEnvelope.of(
                TYPE, PRODUCER, new CourseCohortArchivedDto(COHORT_ID, BASE_ID, null));

        assertThatThrownBy(() -> handler.handle(envelope))
                .isInstanceOf(MalformedEventException.class)
                .hasMessageContaining("missing required fields");
        verifyNoInteractions(processedEventService);
    }

    @Test
    @DisplayName("handle: an event carrying the organization of the course rows processes them under it")
    void handle_firstTime_processesEventUnderItsOrganization() {
        goalsOf(ORG_A);
        openAuctionsOf(ORG_A);
        when(processedEventService.markProcessed(ORG_A, ProcessedEventService.CONSUMER_COURSES_EVENTS, EVENT_ID, TYPE)).thenReturn(true);

        handler.handle(eventWithoutOrganization().withOrganization(ORG_A));

        verify(processedEventService).markProcessed(ORG_A, ProcessedEventService.CONSUMER_COURSES_EVENTS, EVENT_ID, TYPE);
        verify(goalClosureService).cancelGoalsOnCourseArchived(ORG_A, COURSE_ID);
        verify(auctionArchiveService).cancelAuctionsOnCohortArchived(ORG_A, COURSE_ID);
    }

    @Test
    @DisplayName("handle: an event of organization A never cancels the goals or auctions of organization B")
    void handle_crossedOrganization_isRejectedWithoutEffects() {
        goalsOf(ORG_B);
        openAuctionsOf();

        assertThatThrownBy(() -> handler.handle(eventWithoutOrganization().withOrganization(ORG_A)))
                .isInstanceOf(MalformedEventException.class);

        verifyNoInteractions(processedEventService, goalClosureService, auctionArchiveService);
    }

    @Test
    @DisplayName("handle: goals of the course in another organization reject the event even when its own organization "
            + "has some")
    void handle_courseRowsOfAnotherOrganization_rejectTheEvent() {
        goalsOf(ORG_A);
        openAuctionsOf(ORG_B);

        assertThatThrownBy(() -> handler.handle(eventWithoutOrganization().withOrganization(ORG_A)))
                .isInstanceOf(MalformedEventException.class);

        verifyNoInteractions(processedEventService, goalClosureService, auctionArchiveService);
    }

    @Test
    @DisplayName("handle: an event that carries its organization and finds nothing of the course is a recorded no-op")
    void handle_carryingEventWithoutRows_isProcessedUnderItsOrganization() {
        goalsOf();
        openAuctionsOf();
        when(processedEventService.markProcessed(ORG_B, ProcessedEventService.CONSUMER_COURSES_EVENTS, EVENT_ID, TYPE)).thenReturn(true);

        handler.handle(eventWithoutOrganization().withOrganization(ORG_B));

        verify(goalClosureService).cancelGoalsOnCourseArchived(ORG_B, COURSE_ID);
        verify(auctionArchiveService).cancelAuctionsOnCohortArchived(ORG_B, COURSE_ID);
    }

    @Test
    @DisplayName("handle: an event without organization_id is retried even when one organization owns the course rows")
    void handle_eventWithoutOrganization_isRejectedWhenRowsAreUnambiguous() {
        goalsOf(ORG_B);
        openAuctionsOf(ORG_B);

        assertThatThrownBy(() -> handler.handle(eventWithoutOrganization()))
                .isInstanceOf(MissingOrganizationEventException.class);

        verifyNoInteractions(processedEventService, goalClosureService, auctionArchiveService);
    }

    @Test
    @DisplayName("handle: an event organization that differs from any course row is rejected")
    void handle_eventOrganizationMustMatchAllCourseRows() {
        goalsOf(ORG_A);
        openAuctionsOf(ORG_B);

        assertThatThrownBy(() -> handler.handle(eventWithoutOrganization().withOrganization(ORG_A)))
                .isInstanceOf(MalformedEventException.class).hasMessageContaining("local rows");

        verifyNoInteractions(processedEventService, goalClosureService, auctionArchiveService);
    }

    @Test
    @DisplayName("handle: an event without organization_id is retried when the course has no rows")
    void handle_eventWithoutOrganization_withoutRowsIsRejected() {
        goalsOf();
        openAuctionsOf();

        assertThatThrownBy(() -> handler.handle(eventWithoutOrganization()))
                .isInstanceOf(MissingOrganizationEventException.class);

        verifyNoInteractions(processedEventService, goalClosureService, auctionArchiveService);
    }

    @Test
    @DisplayName("handle: an event without organization_id remains rejected when no rows need cancellation")
    void handle_eventWithoutOrganization_isRejectedWithoutRows() {
        goalsOf();
        openAuctionsOf();

        assertThatThrownBy(() -> handler().handle(eventWithoutOrganization()))
                .isInstanceOf(MissingOrganizationEventException.class);

        verifyNoInteractions(processedEventService, goalClosureService, auctionArchiveService);
    }

    @Test
    @DisplayName("handle: an event without organization_id remains rejected when rows are unambiguous")
    void handle_eventWithoutOrganization_isRejectedWithRows() {
        goalsOf(ORG_A);
        openAuctionsOf(ORG_A);

        assertThatThrownBy(() -> handler().handle(eventWithoutOrganization()))
                .isInstanceOf(MissingOrganizationEventException.class);

        verifyNoInteractions(processedEventService, goalClosureService, auctionArchiveService);
    }

    @Test
    @DisplayName("handle: an event carrying its organization is processed even when the course has no auctions")
    void handle_carryingEvent_isProcessedWithoutAuctionRows() {
        goalsOf(ORG_A);
        openAuctionsOf();
        when(processedEventService.markProcessed(ORG_A, ProcessedEventService.CONSUMER_COURSES_EVENTS, EVENT_ID, TYPE)).thenReturn(true);

        handler().handle(eventWithoutOrganization().withOrganization(ORG_A));

        verify(goalClosureService).cancelGoalsOnCourseArchived(ORG_A, COURSE_ID);
    }

    @Test
    @DisplayName("handle: duplicate event is skipped idempotently without throwing")
    void handle_duplicate_skippedIdempotently() {
        goalsOf(ORG_A);
        openAuctionsOf();
        when(processedEventService.markProcessed(ORG_A, ProcessedEventService.CONSUMER_COURSES_EVENTS, EVENT_ID, TYPE)).thenReturn(false);

        handler.handle(eventWithoutOrganization().withOrganization(ORG_A));

        verify(processedEventService).markProcessed(ORG_A, ProcessedEventService.CONSUMER_COURSES_EVENTS, EVENT_ID, TYPE);
        verify(goalClosureService, never()).cancelGoalsOnCourseArchived(any(), any());
        verifyNoInteractions(auctionArchiveService);
    }

    @Test
    @DisplayName("handle: an archive envelope never reaches the unenrollment reaction")
    void handle_archive_doesNotWithdrawStudents() {
        goalsOf(ORG_A);
        openAuctionsOf(ORG_A);
        when(processedEventService.markProcessed(ORG_A, ProcessedEventService.CONSUMER_COURSES_EVENTS, EVENT_ID, TYPE))
                .thenReturn(true);

        handler.handle(eventWithoutOrganization().withOrganization(ORG_A));

        verifyNoInteractions(auctionUnenrollmentService);
    }

    @Test
    @DisplayName("handleStudentUnenrolled: first delivery withdraws the student at the UTC unenrollment time, "
            + "under the organization of the event")
    void handleStudentUnenrolled_firstTime_withdrawsStudent() {
        openAuctionsOf(ORG_A);
        when(processedEventService.markProcessed(ORG_A, ProcessedEventService.CONSUMER_COURSES_EVENTS, EVENT_ID,
                UNENROLLED_TYPE)).thenReturn(true);

        handler.handleStudentUnenrolled(unenrolled(unenrolledPayload()).withOrganization(ORG_A));

        verify(auctionUnenrollmentService).withdrawStudentFromOpenAuctions(ORG_A, COURSE_ID,
                STUDENT_ID.toString(), LocalDateTime.of(2026, 10, 22, 3, 0));
        verifyNoInteractions(goalClosureService, auctionArchiveService);
    }

    @Test
    @DisplayName("handleStudentUnenrolled: an event without organization_id is retried even when auctions exist")
    void handleStudentUnenrolled_eventWithoutOrganization_isRejectedWithAuctions() {
        openAuctionsOf(ORG_B);

        assertThatThrownBy(() -> handler.handleStudentUnenrolled(unenrolled(unenrolledPayload())))
                .isInstanceOf(MissingOrganizationEventException.class);

        verifyNoInteractions(processedEventService, auctionUnenrollmentService);
    }

    @Test
    @DisplayName("handleStudentUnenrolled: an event without organization_id is retried when no auctions exist")
    void handleStudentUnenrolled_eventWithoutOrganizationWithoutAuctions_isRejected() {
        openAuctionsOf();

        assertThatThrownBy(() -> handler.handleStudentUnenrolled(unenrolled(unenrolledPayload())))
                .isInstanceOf(MissingOrganizationEventException.class);

        verifyNoInteractions(processedEventService, auctionUnenrollmentService);
    }

    @Test
    @DisplayName("handleStudentUnenrolled: an event of organization A never withdraws a student of organization B")
    void handleStudentUnenrolled_crossedOrganization_isRejectedWithoutEffects() {
        openAuctionsOf(ORG_B);

        assertThatThrownBy(() -> handler.handleStudentUnenrolled(
                unenrolled(unenrolledPayload()).withOrganization(ORG_A)))
                .isInstanceOf(MalformedEventException.class);

        verifyNoInteractions(processedEventService, auctionUnenrollmentService);
    }

    @Test
    @DisplayName("handleStudentUnenrolled: an event without organization_id is rejected even when auctions exist")
    void handleStudentUnenrolled_eventWithoutOrganizationIsRejectedWithAuctions() {
        openAuctionsOf(ORG_A);

        assertThatThrownBy(() -> handler()
                .handleStudentUnenrolled(unenrolled(unenrolledPayload())))
                .isInstanceOf(MissingOrganizationEventException.class);

        verifyNoInteractions(processedEventService, auctionUnenrollmentService);
    }

    @Test
    @DisplayName("handleStudentUnenrolled: a redelivery with the same event_id is a no-op")
    void handleStudentUnenrolled_duplicate_noOp() {
        openAuctionsOf(ORG_A);
        when(processedEventService.markProcessed(ORG_A, ProcessedEventService.CONSUMER_COURSES_EVENTS, EVENT_ID,
                UNENROLLED_TYPE)).thenReturn(false);

        handler.handleStudentUnenrolled(unenrolled(unenrolledPayload()).withOrganization(ORG_A));

        verifyNoInteractions(auctionUnenrollmentService);
    }

    @Test
    @DisplayName("handleStudentUnenrolled: missing cohort, student or time goes to the DLT")
    void handleStudentUnenrolled_missingFields_throwsMalformedEventException() {
        StudentUnenrolledDto noCohort = new StudentUnenrolledDto(ENROLLMENT_ID, null, STUDENT_ID, "r",
                ACTOR_ID, UNENROLLED_AT);
        StudentUnenrolledDto noStudent = new StudentUnenrolledDto(ENROLLMENT_ID, COHORT_ID, null, "r",
                ACTOR_ID, UNENROLLED_AT);
        StudentUnenrolledDto noTime = new StudentUnenrolledDto(ENROLLMENT_ID, COHORT_ID, STUDENT_ID, "r",
                ACTOR_ID, null);

        for (StudentUnenrolledDto payload : new StudentUnenrolledDto[] {noCohort, noStudent, noTime, null}) {
            assertThatThrownBy(() -> handler.handleStudentUnenrolled(unenrolled(payload)))
                    .isInstanceOf(MalformedEventException.class)
                    .hasMessageContaining("STUDENT_UNENROLLED missing required fields");
        }
        verifyNoInteractions(processedEventService, auctionUnenrollmentService, auctionRepository);
    }

    @Test
    @DisplayName("handleStudentUnenrolled: null envelope or another event type is ignored")
    void handleStudentUnenrolled_otherType_ignored() {
        handler.handleStudentUnenrolled(null);
        handler.handleStudentUnenrolled(EventEnvelope.of("STUDENT_ENROLLED", PRODUCER, unenrolledPayload()));

        verifyNoInteractions(processedEventService, auctionUnenrollmentService);
    }

    private static StudentUnenrolledDto unenrolledPayload() {
        return new StudentUnenrolledDto(ENROLLMENT_ID, COHORT_ID, STUDENT_ID, "Baja solicitada por el alumno",
                ACTOR_ID, UNENROLLED_AT);
    }

    private static EventEnvelope<StudentUnenrolledDto> unenrolled(StudentUnenrolledDto payload) {
        return new EventEnvelope<>(EVENT_ID, CoursesEventHandler.EVENT_TYPE_STUDENT_UNENROLLED, 1,
                Instant.now(), "tema-02-cursos-matricula", payload);
    }
}
