package ar.edu.utn.frc.tup.p4.dashboards.application;

import ar.edu.utn.frc.tup.p4.assessment.similarity.application.SimilarityReadPolicy;
import ar.edu.utn.frc.tup.p4.assessment.similarity.infrastructure.IntegrityBoardRepository;
import ar.edu.utn.frc.tup.p4.dashboards.web.dto.CourseIntegritySummaryResponse;
import ar.edu.utn.frc.tup.p4.dashboards.web.dto.CourseIntegritySummaryResponse.ChallengeCounts;
import ar.edu.utn.frc.tup.p4.dashboards.web.dto.CourseIntegritySummaryResponse.Counts;

import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * The integrity summary of a course, for the Submissions page of the front: per challenge, the submitted attempts
 * whose highest stored similarity with another student's submission is MEDIUM or more. It reads the stored
 * similarity only and never evaluates the behavior flags, so it is one aggregate query. It keeps the access of the
 * integrity board: a teacher of the course.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class CourseIntegritySummaryService {

    /** Challenges in a page when the caller does not ask for a size. */
    public static final int DEFAULT_LIMIT = 50;

    /** Most challenges a page may carry. */
    public static final int MAX_LIMIT = 100;

    /** Longest challenge id a cursor may hold, the Motor challenge id column. */
    private static final int MAX_CURSOR = 255;

    /** Course access shared with the attempt dashboard and the integrity board. */
    private final CourseAttemptSummaryService courseAccess;

    /** The similarity alerts. */
    private final IntegrityBoardRepository alerts;

    /** Which similarity is an alert. */
    private final SimilarityReadPolicy levels;

    /** Time source. */
    private final Clock clock;

    /**
     * Creates the service.
     * @param courseAttemptSummaryService course access
     * @param integrityBoardRepository the similarity alerts
     * @param levelPolicy which similarity is an alert
     * @param timeSource time source
     */
    public CourseIntegritySummaryService(CourseAttemptSummaryService courseAttemptSummaryService,
            IntegrityBoardRepository integrityBoardRepository, SimilarityReadPolicy levelPolicy, Clock timeSource) {
        this.courseAccess = courseAttemptSummaryService;
        this.alerts = integrityBoardRepository;
        this.levels = levelPolicy;
        this.clock = timeSource;
    }

    /**
     * Builds the summary.
     * @param courseId the course cohort
     * @param callerId the gateway validated professor
     * @param cursor the last challenge of the previous page, or null for the first
     * @param limit challenges per page, or null for the default
     * @return the course totals and one page of challenges
     * @throws IllegalArgumentException when the cursor or the limit is invalid
     */
    public CourseIntegritySummaryResponse summarize(String courseId, String callerId, String cursor,
            Integer limit) {
        int size = limit == null ? DEFAULT_LIMIT : limit;
        if (size < 1 || size > MAX_LIMIT) {
            throw new IllegalArgumentException("limit must be between 1 and " + MAX_LIMIT);
        }
        if (cursor != null && cursor.length() > MAX_CURSOR) {
            throw new IllegalArgumentException("cursor is invalid");
        }
        UUID organizationId = courseAccess.authorizeProfessor(courseId, callerId);
        List<ChallengeCounts> all = alerts.countAlertsByChallenge(courseId, organizationId,
                levels.algorithmVersion(), levels.alertThreshold()).stream()
                .map(row -> new ChallengeCounts(row.challengeId(), row.total()))
                .sorted(Comparator.comparing(ChallengeCounts::challengeId)).toList();
        // shortcut: pages in memory because the database already returns one row per challenge (a few dozen per
        // course); page in SQL if a course ever reaches thousands of challenges.
        List<ChallengeCounts> after = cursor == null ? all
                : all.stream().filter(row -> row.challengeId().compareTo(cursor) > 0).toList();
        List<ChallengeCounts> page = after.subList(0, Math.min(size, after.size()));
        String next = after.size() > size ? page.get(page.size() - 1).challengeId() : null;
        long total = all.stream().mapToLong(ChallengeCounts::attemptsWithSimilarityAlert).sum();
        return new CourseIntegritySummaryResponse(courseId, clock.instant(), new Counts(total), next, page);
    }
}
