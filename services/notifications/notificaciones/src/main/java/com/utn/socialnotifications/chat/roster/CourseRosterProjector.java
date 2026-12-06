package com.utn.socialnotifications.chat.roster;

import com.utn.socialnotifications.chat.conversation.CoursePhase;
import com.utn.socialnotifications.chat.conversation.CourseSnapshot;
import com.utn.socialnotifications.chat.roster.model.CourseRosterProcessedEvent;
import com.utn.socialnotifications.chat.roster.repository.CourseRosterProcessedEventRepository;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Applies course events onto {@code chat_course_roster}. Writes are upserts,
 * so a repeated event does not insert a second row.
 */
@Service
public class CourseRosterProjector {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(CourseRosterProjector.class);

    /** Enrollment of one student. */
    public static final String STUDENT_ENROLLED = "STUDENT_ENROLLED";

    /** Cohort started. Rows of that cohort become active. */
    public static final String COHORT_ACTIVATED = "COURSE_COHORT_ACTIVATED";

    /** Cohort archived, the name Tema 02 declared. */
    public static final String COHORT_ARCHIVED = "COURSE_COHORT_ARCHIVED";

    /** Older archive name. Same effect as {@link #COHORT_ARCHIVED}. */
    public static final String COURSE_ARCHIVED = "COURSE_ARCHIVED";

    /** Cohort disabled. */
    public static final String COHORT_DISABLED = "COURSE_COHORT_DISABLED";

    /** Older disabled name. Same effect as {@link #COHORT_DISABLED}. */
    public static final String COURSE_DISABLED = "COURSE_DISABLED";

    /** Stored enrollments. */
    private final CourseRosterRepository roster;

    /** Closes student pairs that lose their last active cohort. */
    private final StudentPairCloser closer;

    /** Idempotency store. */
    private final CourseRosterProcessedEventRepository processedEventRepository;

    /**
     * Creates the projector with idempotency repository.
     *
     * @param courseRoster stored enrollments.
     * @param studentPairCloser what happens when a cohort stops being active.
     * @param processedEvents idempotency repository.
     */
    @Autowired
    public CourseRosterProjector(final CourseRosterRepository courseRoster,
                                 final StudentPairCloser studentPairCloser,
                                 final CourseRosterProcessedEventRepository processedEvents) {
        this.roster = courseRoster;
        this.closer = studentPairCloser;
        this.processedEventRepository = processedEvents;
    }

    /**
     * Creates the projector without an idempotency repository for backward compatibility in tests.
     *
     * @param courseRoster stored enrollments.
     * @param studentPairCloser what happens when a cohort stops being active.
     */
    public CourseRosterProjector(final CourseRosterRepository courseRoster,
                                 final StudentPairCloser studentPairCloser) {
        this(courseRoster, studentPairCloser, null);
    }

    /**
     * Applies one event without an event identifier. Unknown types are ignored.
     *
     * @param eventType event type.
     * @param cohortId cohort, required.
     * @param studentId student, required only for an enrollment.
     */
    @Transactional
    public void apply(final String eventType, final UUID cohortId, final UUID studentId) {
        apply(null, eventType, cohortId, studentId);
    }

    /**
     * Applies one event with idempotency verification. Unknown types are ignored.
     *
     * @param eventId event identifier for idempotency.
     * @param eventType event type.
     * @param cohortId cohort, required.
     * @param studentId student, required only for an enrollment.
     */
    @Transactional
    public void apply(final UUID eventId, final String eventType, final UUID cohortId, final UUID studentId) {
        if (cohortId == null || eventType == null) {
            return;
        }
        if (eventId != null && processedEventRepository != null
                && processedEventRepository.existsByEventId(eventId)) {
            LOGGER.debug("Skipping already processed course roster event {}", eventId);
            return;
        }
        if (STUDENT_ENROLLED.equals(eventType)) {
            enroll(cohortId, studentId);
        } else if (COHORT_ACTIVATED.equals(eventType)) {
            setPhase(cohortId, RosterPhase.ACTIVE);
        } else if (COHORT_ARCHIVED.equals(eventType) || COURSE_ARCHIVED.equals(eventType)) {
            close(cohortId, RosterPhase.ARCHIVED);
        } else if (COHORT_DISABLED.equals(eventType) || COURSE_DISABLED.equals(eventType)) {
            close(cohortId, RosterPhase.DISABLED);
        } else {
            return;
        }
        if (eventId != null && processedEventRepository != null) {
            processedEventRepository.save(new CourseRosterProcessedEvent(eventId, Instant.now()));
        }
    }

    /**
     * Stores an active enrollment. Used by tests that open a student pair
     * without going through Kafka.
     *
     * @param cohortId cohort.
     * @param studentId student.
     */
    @Transactional
    public void enrollActive(final UUID cohortId, final UUID studentId) {
        enroll(cohortId, studentId);
    }

    /**
     * Builds the snapshot of a cohort from the active rows only.
     *
     * @param cohortId cohort.
     * @return snapshot with phase {@link CoursePhase#ACTIVE}.
     */
    @Transactional(readOnly = true)
    public CourseSnapshot activeSnapshot(final UUID cohortId) {
        final Set<UUID> students = roster.findByCourseCohortId(cohortId).stream()
                .filter(entry -> entry.getPhase() == RosterPhase.ACTIVE)
                .map(CourseRosterEntry::getStudentId)
                .collect(Collectors.toSet());
        return new CourseSnapshot(cohortId, CoursePhase.ACTIVE, students, Set.of());
    }

    private void enroll(final UUID cohortId, final UUID studentId) {
        if (studentId == null) {
            return;
        }
        final CourseRosterId id = new CourseRosterId(cohortId, studentId);
        final RosterPhase phase = phaseOf(cohortId);
        roster.findById(id).ifPresentOrElse(
                existing -> existing.setPhase(phase),
                () -> roster.save(new CourseRosterEntry(cohortId, studentId, phase)));
    }

    private void close(final UUID cohortId, final RosterPhase phase) {
        setPhase(cohortId, phase);
        roster.flush();
        closer.onCohortClosed(cohortId);
    }

    private void setPhase(final UUID cohortId, final RosterPhase phase) {
        final List<CourseRosterEntry> rows = roster.findByCourseCohortId(cohortId);
        for (final CourseRosterEntry row : rows) {
            row.setPhase(phase);
        }
    }

    /**
     * Phase a new enrollment inherits. A cohort that already closed stays closed.
     *
     * @param cohortId cohort.
     * @return the phase of an existing row, or active when the cohort is new.
     */
    private RosterPhase phaseOf(final UUID cohortId) {
        final List<CourseRosterEntry> rows = roster.findByCourseCohortId(cohortId);
        if (rows.isEmpty()) {
            return RosterPhase.ACTIVE;
        }
        return rows.get(0).getPhase();
    }
}
