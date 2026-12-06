package ar.edu.utn.frc.tup.p4.reporting.services.lives.impl;

import ar.edu.utn.frc.tup.p4.reporting.configs.StudentLivesProperties;
import ar.edu.utn.frc.tup.p4.reporting.entities.LivesBalanceSource;
import ar.edu.utn.frc.tup.p4.reporting.entities.StudentLivesBalance;
import ar.edu.utn.frc.tup.p4.reporting.services.lives.LivesIds;
import ar.edu.utn.frc.tup.p4.reporting.services.lives.LivesLookup;
import ar.edu.utn.frc.tup.p4.reporting.services.lives.LivesLookupStatus;
import ar.edu.utn.frc.tup.p4.reporting.services.lives.LivesSeed;
import ar.edu.utn.frc.tup.p4.reporting.services.lives.StudentLivesBalanceStore;
import ar.edu.utn.frc.tup.p4.reporting.services.lives.StudentLivesLookupPort;
import ar.edu.utn.frc.tup.p4.reporting.services.lives.StudentLivesSeeder;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

// The panel only schedules the run: it happens on LivesSeedQueue, with no
// request, no transaction and no connection held while T08 answers; what it
// stores shows on the next refresh. A run asks at most max-seeds-per-run
// students with valid ids: those without a row first, then the oldest rows
// due again (SEED and LOOKUP_FAILED after reseed-after, NO_ACCOUNT after
// no-account-retry-after). EVENT rows are never asked: the events keep them.
// A student T08 rejects, or an isolated service failure after a good answer,
// is stored as LOOKUP_FAILED and the run goes on. A service failure on the
// first counted call of a run, or two in a row, means T08 is down: the run
// ends and the course is paused for service-failure-backoff, with one WARN
// per pause. The students that failed join the suspects of the course: they
// go last in the next runs, and when a suspect fails again it is stored as
// LOOKUP_FAILED without counting as first call nor as one in a row. A good
// answer clears it. So after a few runs every student has a row and no bad
// student, alone or with others, keeps the rest unseeded.
/**
 * Seeds from T08 the lives of the students the teacher panel shows.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class T08StudentLivesSeeder implements StudentLivesSeeder {

    /** Service failures in a row that mean T08 is down. */
    static final int FAILURES_TO_PAUSE = 2;

    /** Limits and retry ages of the seed. */
    private final StudentLivesProperties properties;

    /** Lives read of T08; present only while reporting.t08-lives.enabled is on. */
    private final Optional<StudentLivesLookupPort> lookupPort;

    /** Writer of the balances. */
    private final StudentLivesBalanceStore store;

    /** Background runs, one per course at a time. */
    private final LivesSeedQueue seedQueue;

    /** Source of the instants of the seeds and of the pauses. */
    private final Clock clock;

    /** End of the pause of each course after a service failure of T08. */
    private final Map<String, Instant> pausedUntil = new ConcurrentHashMap<>();

    /** Suspects of each course: their failure paused it; they go last. */
    private final Map<String, Set<String>> pausedBy = new ConcurrentHashMap<>();

    /**
     * {@inheritDoc}
     */
    @Override
    public void requestSeed(String courseId, List<String> studentIds, Map<String, StudentLivesBalance> known) {
        if (lookupPort.isEmpty() || studentIds.isEmpty() || !LivesIds.isValidCourse(courseId)) {
            return;
        }
        if (isPaused(courseId)) {
            log.debug("Lives seed of course {} paused after a failure of T08", courseId);
            return;
        }
        List<String> candidates = candidates(courseId, studentIds, known, OffsetDateTime.now(clock));
        if (!candidates.isEmpty()) {
            seedQueue.submit(courseId, () -> run(courseId, candidates));
        }
    }

    /**
     * Asks T08 for the candidates and stores the answers; runs in the queue.
     *
     * @param courseId cohort identifier
     * @param candidates students to ask, in order
     */
    void run(String courseId, List<String> candidates) {
        StudentLivesLookupPort port = lookupPort.orElseThrow();
        Set<String> suspects = suspectsOf(courseId);
        List<LivesSeed> seeds = new ArrayList<>();
        List<String> failedInARow = new ArrayList<>();
        List<LivesSeed> provisional = new ArrayList<>();
        boolean counted = false;
        for (String studentId : candidates) {
            OffsetDateTime asOf = OffsetDateTime.now(clock);
            LivesLookup lookup = port.lookUp(courseId, studentId);
            if (lookup.status() != LivesLookupStatus.SERVICE_UNAVAILABLE) {
                suspects.remove(studentId);
                failedInARow.clear();
                provisional.clear();
                counted = true;
                seeds.add(new LivesSeed(studentId, lookup, asOf));
            } else if (suspects.contains(studentId)) {
                // Its second chance, at the end of the queue: it fails alone.
                seeds.add(new LivesSeed(studentId, LivesLookup.studentRejected(), asOf));
            } else if (!counted || failedInARow.size() + 1 >= FAILURES_TO_PAUSE) {
                // First call or two in a row: T08 is down, not that student.
                seeds.removeAll(provisional);
                failedInARow.add(studentId);
                pause(courseId, failedInARow, seeds.size(), candidates.size());
                break;
            } else {
                failedInARow.add(studentId);
                provisional.add(new LivesSeed(studentId, LivesLookup.studentRejected(), asOf));
                seeds.add(provisional.get(provisional.size() - 1));
            }
        }
        save(courseId, seeds);
    }

    /**
     * Students whose service failure paused the course, kept across runs.
     *
     * @param courseId cohort identifier
     * @return the live set of the course; a good answer takes one out
     */
    private Set<String> suspectsOf(String courseId) {
        return pausedBy.computeIfAbsent(courseId, course -> ConcurrentHashMap.newKeySet());
    }

    /**
     * Tells whether the course is paused after a service failure.
     *
     * @param courseId cohort identifier
     * @return true while the pause lasts
     */
    boolean isPaused(String courseId) {
        Instant until = pausedUntil.get(courseId);
        if (until == null) {
            return false;
        }
        if (clock.instant().isBefore(until)) {
            return true;
        }
        pausedUntil.remove(courseId, until);
        return false;
    }

    /**
     * Stores the answers of a run, never throwing to the queue.
     *
     * @param courseId cohort identifier
     * @param seeds answers of T08
     */
    private void save(String courseId, List<LivesSeed> seeds) {
        if (seeds.isEmpty()) {
            return;
        }
        try {
            int written = store.saveSeeds(courseId, seeds);
            log.debug("Lives seed of course {} stored {} of {} answers", courseId, written, seeds.size());
        } catch (DataAccessException | TransactionException unsaved) {
            log.warn("Lives of course {} read from T08 but not saved: {}", courseId,
                    unsaved.getClass().getSimpleName());
        }
    }

    /**
     * Pauses the course after T08 failed as a service, warning once per pause.
     *
     * @param courseId cohort identifier
     * @param failed students whose failures paused it
     * @param answered students answered before the failure
     * @param total students of the run
     */
    private void pause(String courseId, List<String> failed, int answered, int total) {
        Instant now = clock.instant();
        suspectsOf(courseId).addAll(failed);
        Instant previous = pausedUntil.put(courseId, now.plus(properties.getServiceFailureBackoff()));
        if (previous == null || !now.isBefore(previous)) {
            log.warn("T08 unavailable for the lives of course {} after {} of {} students: not asked again for {}",
                    courseId, answered, total, properties.getServiceFailureBackoff());
        }
    }

    /**
     * Students to ask, in order and within the per-run limit.
     * @param courseId cohort identifier
     * @param studentIds students of the panel
     * @param known stored balances by student id
     * @param now current instant
     * @return no row first, then due rows, last those that paused the course
     */
    private List<String> candidates(String courseId, List<String> studentIds,
                                    Map<String, StudentLivesBalance> known, OffsetDateTime now) {
        Set<String> missing = new LinkedHashSet<>();
        List<StudentLivesBalance> due = new ArrayList<>();
        for (String studentId : studentIds) {
            StudentLivesBalance balance = known.get(studentId);
            if (!LivesIds.isValid(studentId)) {
                continue;
            }
            if (balance == null) {
                missing.add(studentId);
            } else if (isDue(balance, now)) {
                due.add(balance);
            }
        }
        due.sort(Comparator.comparing(StudentLivesBalance::getAsOf));
        Set<String> ordered = new LinkedHashSet<>(missing);
        due.forEach(balance -> ordered.add(balance.getStudentId()));
        Set<String> last = Set.copyOf(pausedBy.getOrDefault(courseId, Set.of()));
        List<String> rotated = new ArrayList<>();
        ordered.stream().filter(studentId -> !last.contains(studentId)).forEach(rotated::add);
        ordered.stream().filter(last::contains).forEach(rotated::add);
        return List.copyOf(rotated.subList(0, Math.min(rotated.size(), properties.getMaxSeedsPerRun())));
    }

    /**
     * Tells whether a stored row must be asked again.
     *
     * @param balance the stored row
     * @param now current instant
     * @return false for an EVENT row, true for others older than their age
     */
    private boolean isDue(StudentLivesBalance balance, OffsetDateTime now) {
        if (balance.getSource() == LivesBalanceSource.EVENT) {
            return false;
        }
        Duration age = balance.getSource() == LivesBalanceSource.NO_ACCOUNT
                ? properties.getNoAccountRetryAfter()
                : properties.getReseedAfter();
        return balance.getAsOf().isBefore(now.minus(age));
    }
}
