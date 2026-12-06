package ar.edu.utn.frc.tup.p4.dashboards.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.AttemptEnvironmentModePort;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.FlagEvaluator;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.FlagCategory;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.FlagCode;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.TimelineFlag;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.EvidenceSessionReadRepository;
import ar.edu.utn.frc.tup.p4.assessment.similarity.application.SimilarityReadPolicy;
import ar.edu.utn.frc.tup.p4.assessment.similarity.application.SimilarityQueryService;
import ar.edu.utn.frc.tup.p4.assessment.similarity.infrastructure.IntegrityBoardRepository;
import ar.edu.utn.frc.tup.p4.dashboards.web.dto.CourseIntegrityResponse;

import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

/**
 * The integrity board of a challenge in a course: one row per attempt with how many signals to review it has, how
 * many say the evidence may be incomplete, and its highest similarity with another submission of the course. It
 * reuses the course access of the attempt dashboard (teaching assignment and organization) and the flags the
 * evidence panel already shows. It ranks attempts to open first; it never states a verdict and has no score.
 *
 * <p>Flags are evaluated for the page only, so a page is bounded by {@link #MAX_LIMIT}.
 */
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidInstantiatingObjectsInLoops"})
public class CourseIntegrityService {

    /** Rows in a page when the caller does not ask for a size. */
    public static final int DEFAULT_LIMIT = 50;

    /** Most rows a page may carry. */
    public static final int MAX_LIMIT = 100;

    /** Longest text the board can be searched by. */
    public static final int MAX_SEARCH = 100;

    /** Longest attempt id a cursor may hold. */
    private static final int MAX_CURSOR = 36;

    /** Course access checks shared with the attempt dashboard. */
    private final CourseAttemptSummaryService courseAccess;

    /** Attempts and their highest similarity. */
    private final IntegrityBoardRepository repository;

    /** The flags of an attempt. */
    private final FlagEvaluator flags;

    /** Whether an attempt has any evidence to evaluate. */
    private final EvidenceSessionReadRepository sessions;

    /** Where an attempt ran. */
    private final AttemptEnvironmentModePort environmentMode;

    /** Time source. */
    private final Clock clock;

    /** Attention the highest similarity asks for. */
    private final SimilarityReadPolicy levels;

    /**
     * Creates the service.
     * @param courseAttemptSummaryService course access checks
     * @param integrityBoardRepository attempts and their highest similarity
     * @param flagEvaluator the flags of an attempt
     * @param evidenceSessionReadRepository whether an attempt has evidence
     * @param attemptEnvironmentMode where an attempt ran
     * @param timeSource time source
     * @param levelPolicy attention the highest similarity asks for
     */
    @SuppressWarnings("PMD.ExcessiveParameterList")
    public CourseIntegrityService(CourseAttemptSummaryService courseAttemptSummaryService,
            IntegrityBoardRepository integrityBoardRepository, FlagEvaluator flagEvaluator,
            EvidenceSessionReadRepository evidenceSessionReadRepository,
            AttemptEnvironmentModePort attemptEnvironmentMode, Clock timeSource, SimilarityReadPolicy levelPolicy) {
        this.courseAccess = courseAttemptSummaryService;
        this.repository = integrityBoardRepository;
        this.flags = flagEvaluator;
        this.sessions = evidenceSessionReadRepository;
        this.environmentMode = attemptEnvironmentMode;
        this.clock = timeSource;
        this.levels = levelPolicy;
    }

    /**
     * Reads one page of the board.
     * @param courseId the course cohort
     * @param challengeId the challenge
     * @param cursor the last attempt of the previous page, or null for the first
     * @param limit rows per page, or null for the default
     * @param callerId the gateway validated professor
     * @return the page
     * @throws IllegalArgumentException when the challenge, the cursor or the limit is invalid
     */
    public CourseIntegrityResponse board(String courseId, String challengeId, String cursor, Integer limit,
            String callerId) {
        return board(courseId, challengeId, cursor, limit, null, callerId);
    }

    /**
     * Reads one page of the board, keeping only the attempts whose student or attempt id contains a text. The
     * cursor and the order by attempt id do not change. The board only knows the student id, so a name cannot be
     * searched here.
     * @param courseId the course cohort
     * @param challengeId the challenge
     * @param cursor the last attempt of the previous page, or null for the first
     * @param limit rows per page, or null for the default
     * @param search text to look for, or null or blank for every attempt
     * @param callerId the gateway validated professor
     * @return the page
     * @throws IllegalArgumentException when the challenge, the cursor, the limit or the search is invalid
     */
    public CourseIntegrityResponse board(String courseId, String challengeId, String cursor, Integer limit,
            String search, String callerId) {
        if (challengeId == null || challengeId.isBlank()) {
            throw new IllegalArgumentException("challenge_id is required");
        }
        int size = limit == null ? DEFAULT_LIMIT : limit;
        if (size < 1 || size > MAX_LIMIT) {
            throw new IllegalArgumentException("limit must be between 1 and " + MAX_LIMIT);
        }
        if (cursor != null && cursor.length() > MAX_CURSOR) {
            throw new IllegalArgumentException("cursor is invalid");
        }
        String text = search == null || search.isBlank() ? null : search.strip();
        if (text != null && text.length() > MAX_SEARCH) {
            throw new IllegalArgumentException("search must have at most " + MAX_SEARCH + " characters");
        }
        UUID organizationId = courseAccess.authorizeProfessor(courseId, callerId);
        String after = cursor == null ? "" : cursor;
        List<IntegrityBoardRepository.BoardAttempt> found = text == null
                ? repository.findAttempts(courseId, challengeId, organizationId, after, levels.algorithmVersion(),
                        size + 1)
                : repository.findAttempts(courseId, challengeId, organizationId, after, levels.algorithmVersion(),
                        size + 1, text);
        List<IntegrityBoardRepository.BoardAttempt> page = found.subList(0, Math.min(size, found.size()));
        List<CourseIntegrityResponse.Row> rows = page.stream().map(this::row).toList();
        String next = found.size() > size ? page.get(page.size() - 1).attemptId() : null;
        return new CourseIntegrityResponse(courseId, challengeId, clock.instant(), next, rows);
    }

    private CourseIntegrityResponse.Row row(IntegrityBoardRepository.BoardAttempt attempt) {
        List<TimelineFlag> attemptFlags = sessions.hasSessions(attempt.attemptId())
                ? flags.evaluate(attempt.attemptId()) : List.of();
        int review = (int) attemptFlags.stream()
                .filter(flag -> FlagCategory.REVIEW_SIGNAL.name().equals(flag.category())).count();
        int integrity = (int) attemptFlags.stream()
                .filter(flag -> FlagCategory.EVIDENCE_INTEGRITY.name().equals(flag.category())).count();
        int priority = (int) attemptFlags.stream().filter(flag -> FlagCode.countsForReviewPriority(flag.code()))
                .count();
        return new CourseIntegrityResponse.Row(attempt.attemptId(), attempt.studentId(), attempt.submitted(), review,
                integrity, priority, attempt.maxSimilarity(), levels.levelOf(attempt.maxSimilarity()),
                attempt.jobStatus() == null ? SimilarityQueryService.NOT_REGISTERED : attempt.jobStatus(),
                environmentMode.modeOf(attempt.attemptId()).name(), attempt.attemptOrdinal(),
                attempt.submittedAt(), attempt.correctionStatus(), attempt.quality(), attempt.mostSimilarAttemptId(),
                attempt.mostSimilarStudentId());
    }
}
