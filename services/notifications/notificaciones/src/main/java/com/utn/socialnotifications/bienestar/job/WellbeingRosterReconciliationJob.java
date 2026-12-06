package com.utn.socialnotifications.bienestar.job;

import com.utn.socialnotifications.bienestar.model.WellbeingSignals;
import com.utn.socialnotifications.bienestar.repository.WellbeingSignalsRepository;
import com.utn.socialnotifications.bienestar.service.WellbeingRecalculationService;
import com.utn.socialnotifications.chat.roster.CourseRosterEntry;
import com.utn.socialnotifications.chat.roster.CourseRosterRepository;
import com.utn.socialnotifications.chat.roster.RosterPhase;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Opens a wellbeing row for every student of the roster and deactivates the rows of students who
 * left.
 *
 * <p>This is what makes the sadness of an inactive student visible: the student who never generates
 * an event would otherwise have no row at all. A course without projected roster is left untouched,
 * because an empty roster means "not known yet", never "nobody is enrolled".</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class WellbeingRosterReconciliationJob {

    /** Roster store. */
    private final CourseRosterRepository rosterRepository;

    /** Signals store. */
    private final WellbeingSignalsRepository signalsRepository;

    /** Queue. */
    private final WellbeingRecalculationService recalculationService;

    /** Clock. */
    private final Clock clock;

    /**
     * Creates the job.
     *
     * @param roster roster store.
     * @param signals signals store.
     * @param recalculations queue.
     * @param serviceClock clock.
     */
    public WellbeingRosterReconciliationJob(final CourseRosterRepository roster,
                                            final WellbeingSignalsRepository signals,
                                            final WellbeingRecalculationService recalculations,
                                            final Clock serviceClock) {
        this.rosterRepository = roster;
        this.signalsRepository = signals;
        this.recalculationService = recalculations;
        this.clock = serviceClock;
    }

    /**
     * Reconciles the stored signals with the course roster.
     */
    @Scheduled(cron = "${app.bienestar.roster-reconciliation-cron:0 30 4 * * *}")
    @Transactional
    public void reconcile() {
        final Map<UUID, Set<UUID>> activeStudentsByCourse = new HashMap<>();
        final Set<UUID> coursesWithRoster = new HashSet<>();
        collectRoster(activeStudentsByCourse, coursesWithRoster);
        final Instant now = clock.instant();
        createMissingRows(activeStudentsByCourse, now);
        deactivateStudentsWhoLeft(activeStudentsByCourse, coursesWithRoster, now);
    }

    /**
     * Groups the roster: every known course, and the students who are still active in it.
     *
     * @param activeStudentsByCourse active students per course, filled by this method.
     * @param coursesWithRoster courses that have at least one roster row, filled by this method.
     */
    @SuppressWarnings("PMD.AvoidInstantiatingObjectsInLoops")
    private void collectRoster(final Map<UUID, Set<UUID>> activeStudentsByCourse,
                               final Set<UUID> coursesWithRoster) {
        for (final CourseRosterEntry entry : rosterRepository.findAll()) {
            coursesWithRoster.add(entry.getCourseCohortId());
            if (entry.getPhase() == RosterPhase.ACTIVE) {
                activeStudentsByCourse.computeIfAbsent(entry.getCourseCohortId(), key -> new HashSet<>())
                        .add(entry.getStudentId());
            }
        }
    }

    /**
     * Creates the missing rows, one per student of the roster.
     *
     * @param activeStudentsByCourse active students per course.
     * @param now moment of the row creation.
     */
    @SuppressWarnings("PMD.AvoidInstantiatingObjectsInLoops")
    private void createMissingRows(final Map<UUID, Set<UUID>> activeStudentsByCourse, final Instant now) {
        for (final Map.Entry<UUID, Set<UUID>> course : activeStudentsByCourse.entrySet()) {
            for (final UUID studentId : course.getValue()) {
                if (signalsRepository.findByStudentIdAndCourseId(studentId, course.getKey()).isEmpty()) {
                    signalsRepository.save(new WellbeingSignals(studentId, course.getKey(), now));
                    recalculationService.enqueue(studentId, course.getKey());
                }
            }
        }
    }

    private void deactivateStudentsWhoLeft(final Map<UUID, Set<UUID>> activeStudentsByCourse,
                                           final Set<UUID> coursesWithRoster, final Instant now) {
        for (final WellbeingSignals signals : signalsRepository.findByActiveTrue()) {
            if (!coursesWithRoster.contains(signals.getCourseId())) {
                continue;
            }
            final Set<UUID> activeStudents = activeStudentsByCourse.getOrDefault(signals.getCourseId(), Set.of());
            if (!activeStudents.contains(signals.getStudentId()) && signals.deactivate(now)) {
                signalsRepository.save(signals);
            }
        }
    }
}
