package ar.edu.utn.frc.tup.p4.reporting.services.practice;

import ar.edu.utn.frc.tup.p4.reporting.configs.t05.PracticeClientConfig;
import ar.edu.utn.frc.tup.p4.reporting.entities.CourseOrganization;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Refreshes the attempt counts of every known course from Practicals (T05).
 * A course that fails does not stop the others, unless the peer would fail
 * all of them (a rejected token, an outage): then the run ends at once and
 * the next one tries again.
 */
// The @param of every record component exceeds PMD CommentSize; Checkstyle requires them.
@SuppressWarnings("PMD.CommentSize")
@Slf4j
@Service
@RequiredArgsConstructor
@ConditionalOnProperty(name = PracticeClientConfig.ENABLED_PROPERTY, havingValue = "true")
public class PracticeSummarySyncService {

    /** Reads and writes the counts, a course at a time. */
    private final PracticeSummaryStore store;

    /** Reads the summary of a course from Practicals. */
    private final PracticeSummaryFetcher fetcher;

    /** Source of the instant of each answer. */
    private final Clock clock;

    /**
     * Asks Practicals for every known course and keeps the answers.
     *
     * @return what the run did
     */
    public SyncReport refreshAll() {
        Instant startedAt = clock.instant();
        List<CourseOrganization> courses = store.coursesToRefresh();
        int stored = 0;
        int withoutData = 0;
        int skipped = 0;
        boolean stopped = false;
        for (CourseOrganization course : courses) {
            PracticeSummaryFetch fetch = fetcher.fetch(course.getCourseId(), course.getOrganizationId());
            if (fetch.kind() == PracticeSummaryFetch.Kind.STOP) {
                stopped = true;
                break;
            }
            switch (fetch.kind()) {
                case FOUND -> {
                    store.save(course.getCourseId(), course.getOrganizationId(), fetch.attempts(),
                            OffsetDateTime.now(clock));
                    stored++;
                }
                case NO_DATA -> {
                    store.remove(course.getCourseId());
                    withoutData++;
                }
                default -> skipped++;
            }
        }
        SyncReport report = new SyncReport(courses.size(), stored, withoutData, skipped, stopped);
        log.info("Attempt summaries of Practicals: {} courses, {} stored, {} without attempts, {} skipped{}, "
                        + "took {} s (the lock must outlast it)",
                report.courses(), report.stored(), report.withoutData(), report.skipped(),
                report.stopped() ? ", stopped by the peer" : "",
                Duration.between(startedAt, clock.instant()).toSeconds());
        return report;
    }

    /**
     * What a refresh run did.
     *
     * @param courses courses it was going to ask for
     * @param stored courses whose counters were stored
     * @param withoutData courses Practicals has no attempts for
     * @param skipped courses that could not be read
     * @param stopped whether the run ended early because the peer fails every course
     */
    public record SyncReport(int courses, int stored, int withoutData, int skipped, boolean stopped) {
    }
}
