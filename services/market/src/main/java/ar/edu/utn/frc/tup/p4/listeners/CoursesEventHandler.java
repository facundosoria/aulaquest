package ar.edu.utn.frc.tup.p4.listeners;

import ar.edu.utn.frc.tup.p4.dtos.events.CourseCohortArchivedDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.StudentUnenrolledDto;
import ar.edu.utn.frc.tup.p4.exceptions.MalformedEventException;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.GoalRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionArchiveService;
import ar.edu.utn.frc.tup.p4.services.AuctionUnenrollmentService;
import ar.edu.utn.frc.tup.p4.services.GoalClosureService;
import ar.edu.utn.frc.tup.p4.services.ProcessedEventService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Transport-agnostic handler for {@code courses.events} (US-9476 T02,
 * DEC-029 D24). Whitelists {@code COURSE_COHORT_ARCHIVED} and
 * {@code STUDENT_UNENROLLED} and ignores unhandled events. Shared by
 * {@link CoursesEventsKafkaListener} and test callers. An archived cohort
 * cancels its collective goals and its draft, scheduled and open auctions
 * (US-8398 T02, DEC-014, issue #357) in the same transaction; an
 * unenrolled student is withdrawn from the open
 * auctions of the cohort, which go on for the others (US-8398 T03).
 *
 * <p>Idempotency is guaranteed by {@link ProcessedEventService} using the
 * envelope {@code eventId} within a database transaction.</p>
 *
 * <p>Every tenant event must carry {@code organization_id} before any effect.
 * Goals or auctions of the course in another organization reject the event.
 * An event without organization is retried and dead-lettered, including when
 * Market has no matching rows.</p>
 */
@Component
@RequiredArgsConstructor
public class CoursesEventHandler {

    /**
     * Envelope {@code eventType} emitted by Cursos when a cohort is archived.
     */
    public static final String EVENT_TYPE_COURSE_COHORT_ARCHIVED = "COURSE_COHORT_ARCHIVED";

    /**
     * Envelope {@code eventType} emitted by Cursos when a student's enrollment
     * is withdrawn ({@code tpi-course#193}).
     */
    public static final String EVENT_TYPE_STUDENT_UNENROLLED = "STUDENT_UNENROLLED";

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(CoursesEventHandler.class);

    /**
     * Whitelist of event types consumed by this handler.
     */
    private static final Set<String> CONSUMED_EVENT_TYPES = Set.of(
            EVENT_TYPE_COURSE_COHORT_ARCHIVED,
            EVENT_TYPE_STUDENT_UNENROLLED
    );

    /**
     * Idempotent-consumption dedupe service by {@code eventId}.
     */
    private final ProcessedEventService processedEventService;

    /**
     * Short-transaction boundary for dedupe write and domain reaction.
     */
    private final TransactionTemplate transactionTemplate;

    /**
     * Service used to cancel collective goals on course archive.
     */
    private final GoalClosureService goalClosureService;

    /**
     * Service used to cancel auctions on course archive (US-8398 T02, issue #357).
     */
    private final AuctionArchiveService auctionArchiveService;

    /**
     * Goals of the archived course, to find the organizations the event affects.
     */
    private final GoalRepository goalRepository;

    /**
     * Auctions of the archived course, to find the organizations the event affects.
     */
    private final AuctionRepository auctionRepository;

    /**
     * Service used to withdraw an unenrolled student's bids (US-8398 T03).
     */
    private final AuctionUnenrollmentService auctionUnenrollmentService;

    /**
     * Tells whether this handler consumes the given event type.
     *
     * @param eventType the envelope's {@code eventType}
     * @return {@code true} when the event is whitelisted
     */
    public static boolean consumes(String eventType) {
        return eventType != null && CONSUMED_EVENT_TYPES.contains(eventType);
    }

    /**
     * Handles one {@code COURSE_COHORT_ARCHIVED} envelope.
     *
     * @param envelope parsed envelope
     * @throws MalformedEventException if payload or required fields are missing
     */
    public void handle(EventEnvelope<CourseCohortArchivedDto> envelope) {
        if (envelope == null) {
            return;
        }
        if (!EVENT_TYPE_COURSE_COHORT_ARCHIVED.equals(envelope.eventType())) {
            LOGGER.debug("Ignoring unhandled event on courses topic: eventId={}, eventType={}",
                    envelope.eventId(), envelope.eventType());
            return;
        }

        CourseCohortArchivedDto payload = envelope.payload();
        if (payload == null || payload.courseCohortId() == null || payload.archivedAt() == null) {
            throw new MalformedEventException(
                    "COURSE_COHORT_ARCHIVED missing required fields (courseCohortId, archivedAt): eventId="
                            + envelope.eventId());
        }

        String courseId = payload.courseCohortId().toString();
        UUID organizationId = envelope.requireOrganizationId(organizationsOfCourse(courseId));

        Boolean processed = transactionTemplate.execute(status -> {
            boolean firstTime = processedEventService.markProcessed(organizationId,
                    ProcessedEventService.CONSUMER_COURSES_EVENTS, envelope.eventId(), envelope.eventType());
            if (!firstTime) {
                LOGGER.info("Duplicate courses event, no-op: eventId={}, eventType={}, organizationId={}",
                        envelope.eventId(), envelope.eventType(), organizationId);
                return false;
            }
            LOGGER.info("Processing COURSE_COHORT_ARCHIVED: cohortId={}, archivedAt={}, eventId={}, "
                    + "organizationId={}", payload.courseCohortId(), payload.archivedAt(), envelope.eventId(),
                    organizationId);
            goalClosureService.cancelGoalsOnCourseArchived(organizationId, courseId);
            auctionArchiveService.cancelAuctionsOnCohortArchived(organizationId, courseId);
            return true;
        });

        if (Boolean.TRUE.equals(processed)) {
            LOGGER.info("AUDIT COURSE_COHORT_ARCHIVED handled successfully: cohortId={}, eventId={}",
                    payload.courseCohortId(), envelope.eventId());
        }
    }

    /**
     * Organizations that own the rows of the course: its non-deleted goals and
     * its auctions in any state, so a redelivery after
     * the open ones were cancelled still resolves to the same organization
     * and dedupes.
     *
     * @param courseId the archived course cohort
     * @return the distinct organizations, empty when Market has nothing of that
     *     course
     */
    private Set<UUID> organizationsOfCourse(String courseId) {
        Set<UUID> organizations = new HashSet<>(goalRepository.findOrganizationIdsByCourseId(courseId));
        organizations.addAll(auctionRepository.findOrganizationIdsByCourseId(courseId));
        return organizations;
    }

    /**
     * Handles one {@code STUDENT_UNENROLLED} envelope: withdraws the student
     * from the open auctions of the cohort without requesting any release,
     * because Accounting releases those holds itself with
     * {@code ACCOUNT_DEACTIVATED} ({@code tpi-market#200}). Cursos keeps the
     * {@code event_id} across its retries, so the dedupe makes a redelivery a
     * no-op. The event is processed under the organization that owns the
     * auctions of the cohort, resolved like the archive: it is checked against
     * the event's {@code organization_id}. A tenant event without the field
     * is retried and dead-lettered even when Market has no matching auction.
     *
     * @param envelope parsed envelope
     * @throws MalformedEventException if payload or required fields are missing
     */
    public void handleStudentUnenrolled(EventEnvelope<StudentUnenrolledDto> envelope) {
        if (envelope == null) {
            return;
        }
        if (!EVENT_TYPE_STUDENT_UNENROLLED.equals(envelope.eventType())) {
            LOGGER.debug("Ignoring unhandled event on courses topic: eventId={}, eventType={}",
                    envelope.eventId(), envelope.eventType());
            return;
        }

        StudentUnenrolledDto payload = envelope.payload();
        if (payload == null || payload.courseCohortId() == null || payload.studentId() == null
                || payload.unenrolledAt() == null) {
            throw new MalformedEventException(
                    "STUDENT_UNENROLLED missing required fields (courseCohortId, studentId, unenrolledAt): eventId="
                            + envelope.eventId());
        }

        String courseId = payload.courseCohortId().toString();
        Set<UUID> organizations = new HashSet<>(auctionRepository.findOrganizationIdsByCourseId(courseId));
        UUID organizationId = envelope.requireOrganizationId(organizations);

        Integer withdrawn = transactionTemplate.execute(status -> {
            boolean firstTime = processedEventService.markProcessed(organizationId,
                    ProcessedEventService.CONSUMER_COURSES_EVENTS, envelope.eventId(), envelope.eventType());
            if (!firstTime) {
                LOGGER.info("Duplicate courses event, no-op: eventId={}, eventType={}, organizationId={}",
                        envelope.eventId(), envelope.eventType(), organizationId);
                return null;
            }
            LOGGER.info("Processing STUDENT_UNENROLLED: cohortId={}, studentId={}, enrollmentId={}, eventId={}, "
                            + "organizationId={}",
                    payload.courseCohortId(), payload.studentId(), payload.enrollmentId(), envelope.eventId(),
                    organizationId);
            return auctionUnenrollmentService.withdrawStudentFromOpenAuctions(organizationId, courseId,
                    payload.studentId().toString(),
                    LocalDateTime.ofInstant(payload.unenrolledAt(), ZoneOffset.UTC));
        });

        if (withdrawn != null) {
            LOGGER.info("AUDIT STUDENT_UNENROLLED handled successfully: cohortId={}, studentId={}, "
                            + "auctionsWithdrawn={}, eventId={}",
                    payload.courseCohortId(), payload.studentId(), withdrawn, envelope.eventId());
        }
    }
}
