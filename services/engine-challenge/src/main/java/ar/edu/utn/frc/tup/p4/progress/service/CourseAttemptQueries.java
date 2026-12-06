package ar.edu.utn.frc.tup.p4.progress.service;

import ar.edu.utn.frc.tup.p4.progress.model.CourseAttemptFilter;
import ar.edu.utn.frc.tup.p4.progress.model.CourseChallengeAttemptFilter;
import ar.edu.utn.frc.tup.p4.progress.model.CourseAttemptOrder;
import ar.edu.utn.frc.tup.p4.progress.model.StudentLatestAttemptFilter;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.ChallengeTrackingSummaryResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.StudentLatestAttemptResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptReversalDetailResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.CourseAttemptResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import java.math.BigDecimal;
import java.util.Collection;
import java.util.Arrays;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Assembles course attempt reviews for professors and administrators. */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class CourseAttemptQueries {
    /** Largest review page; a bigger course is read page by page (06-H8). */
    public static final int MAX_PAGE_SIZE = 2000;

    /** All lifecycle status wire names, passed when no status filter restricts latest attempts. */
    private static final List<String> ALL_STATUS_NAMES = Arrays.stream(AttemptStatus.values())
            .map(AttemptStatus::name)
            .toList();

    /** Stand-in id that keeps an unused IN list from being empty. */
    private static final List<UUID> NO_IDS = List.of(new UUID(0L, 0L));

    /** Global challenge queries for existence and type checks. */
    private final ChallengeRepository challengeRepository;
    /** Course-scoped attempt persistence queries. */
    private final AttemptRepository attemptRepository;
    /** Academic result lookup for score and verdict mapping. */
    private final AttemptResultRepository attemptResultRepository;
    /** Progress-specific course access authorization checks. */
    private final ProgressAccessPolicy accessPolicy;
    /** Reversal and Accounting outcome views for course attempts. */
    private final AttemptOutcomeViews outcomeViews;

    /**
     * Reads all attempts of a challenge within a course context for professor review.
     *
     * @param requesterId authenticated requester
     * @param requesterRoles authenticated roles
     * @param organizationId requester's organization; nothing of another one is read
     * @param courseId course identifier
     * @param challengeId challenge identifier
     * @param filter optional status and student restrictions, null for none
     * @param page requested page, at most {@link #MAX_PAGE_SIZE} attempts
     * @return one page of the attempts of all students in the course, newest first
     */
    @Transactional(readOnly = true)
    public Page<CourseAttemptResponse> getCourseChallengeAttempts(
            UUID requesterId,
            Collection<String> requesterRoles,
            UUID organizationId,
            UUID courseId,
            UUID challengeId,
            CourseChallengeAttemptFilter filter,
            Pageable page) {
        accessPolicy.validateCourseAccess(requesterId, requesterRoles, organizationId, courseId);
        CourseChallengeAttemptFilter effective = filter == null ? CourseChallengeAttemptFilter.NONE : filter;
        AttemptStatus status = effective.status();

        if (challengeRepository.findById(challengeId).filter(found -> found.belongsTo(organizationId)).isEmpty()) {
            throw new ChallengeNotFoundException(challengeId);
        }

        boolean practicalChallenge = challengeRepository.existsByIdAndType(challengeId, ChallengeType.PRACTICAL);
        Page<AttemptEntity> attempts = attemptRepository.findTeacherReviewAttempts(
                organizationId, courseId, challengeId,
                status == null ? Arrays.asList(AttemptStatus.values()) : List.of(status),
                effective.hasStudents(), idsOrPlaceholder(effective.studentIds()),
                page);

        if (attempts.isEmpty()) {
            return new PageImpl<>(List.of(), attempts.getPageable(), attempts.getTotalElements());
        }

        List<UUID> attemptIds = attempts.stream().map(AttemptEntity::getId).toList();
        Map<UUID, AttemptResultEntity> resultsByAttemptId = attemptResultRepository.findByAttemptIdIn(attemptIds)
                .stream().collect(Collectors.toMap(
                        AttemptResultEntity::getAttemptId,
                        Function.identity(),
                        (existing, candidate) -> existing));

        Map<UUID, AttemptReversalDetailResponse> reversalsByAttemptId = outcomeViews.reversalViews(attemptIds);

        return attempts.map(attempt -> toCourseAttemptResponse(
                attempt,
                resultsByAttemptId.get(attempt.getId()),
                practicalChallenge,
                reversalsByAttemptId.get(attempt.getId())));
    }

    /**
     * Lists the attempts of a whole course that wait for a correction.
     *
     * <p>Without a status filter it returns the attempts awaiting correction or manual grading,
     * which is what the professor's pending queue shows; passing states widens or narrows that
     * selection. The course membership check is the one every professor-facing read applies.
     *
     * @param requesterId authenticated requester
     * @param requesterRoles authenticated roles
     * @param organizationId requester's organization; nothing of another one is read
     * @param courseId course cohort identifier
     * @param statuses lifecycle states to include, empty for the pending queue
     * @param filter optional challenge and student restrictions, null for none
     * @param page requested page, at most {@link #MAX_PAGE_SIZE} attempts; its sort is the requested order and an
     *     unsorted page lists the newest start first
     * @return one page of the matching attempts of every student in the course in the requested order
     */
    @Transactional(readOnly = true)
    public Page<CourseAttemptResponse> getCourseAttempts(
            UUID requesterId,
            Collection<String> requesterRoles,
            UUID organizationId,
            UUID courseId,
            Collection<AttemptStatus> statuses,
            CourseAttemptFilter filter,
            Pageable page) {
        accessPolicy.validateCourseAccess(requesterId, requesterRoles, organizationId, courseId);

        Collection<AttemptStatus> effectiveStatuses = statuses == null || statuses.isEmpty()
                ? ProgressRules.PENDING_CORRECTION_STATES
                : statuses;
        CourseAttemptFilter effectiveFilter = filter == null ? CourseAttemptFilter.NONE : filter;
        Page<AttemptEntity> attempts = attemptRepository.findTeacherReviewQueue(
                organizationId, courseId, effectiveStatuses,
                effectiveFilter.scope(), idsOrPlaceholder(effectiveFilter.challengeIds()),
                idsOrPlaceholder(effectiveFilter.studentIds()),
                page.getSort().isSorted() ? page
                        : PageRequest.of(page.getPageNumber(), page.getPageSize(), CourseAttemptOrder.defaultSort()));
        if (attempts.isEmpty()) {
            return new PageImpl<>(List.of(), attempts.getPageable(), attempts.getTotalElements());
        }

        List<UUID> attemptIds = attempts.stream().map(AttemptEntity::getId).toList();
        Map<UUID, AttemptResultEntity> resultsByAttemptId = attemptResultRepository.findByAttemptIdIn(attemptIds)
                .stream().collect(Collectors.toMap(
                        AttemptResultEntity::getAttemptId,
                        Function.identity(),
                        (existing, candidate) -> existing));
        Map<UUID, ChallengeType> challengeTypes = challengeTypes(attempts.getContent());

        Map<UUID, AttemptReversalDetailResponse> reversalsByAttemptId = outcomeViews.reversalViews(attemptIds);

        return attempts.map(attempt -> toCourseAttemptResponse(
                attempt,
                resultsByAttemptId.get(attempt.getId()),
                ChallengeType.PRACTICAL == challengeTypes.get(attempt.getChallengeId()),
                reversalsByAttemptId.get(attempt.getId())));
    }

    private static Collection<UUID> idsOrPlaceholder(Collection<UUID> ids) {
        return ids.isEmpty() ? NO_IDS : ids;
    }

    /**
     * Pages the latest attempt of every student of a challenge in a course.
     *
     * <p>Latest-attempt selection, status filtering, ordering and pagination run in the database;
     * only the attempts of the requested page are loaded for mapping.
     *
     * @param requesterId authenticated requester
     * @param requesterRoles authenticated roles
     * @param organizationId requester's organization; nothing of another one is read
     * @param courseId course cohort identifier
     * @param challengeId challenge identifier
     * @param filter students, latest-attempt states and order
     * @param page requested page of students
     * @return one page of students with their latest attempt, and the number of students after the filters
     */
    @Transactional(readOnly = true)
    public Page<StudentLatestAttemptResponse> getStudentLatestAttempts(
            UUID requesterId,
            Collection<String> requesterRoles,
            UUID organizationId,
            UUID courseId,
            UUID challengeId,
            StudentLatestAttemptFilter filter,
            Pageable page) {
        accessPolicy.validateCourseAccess(requesterId, requesterRoles, organizationId, courseId);
        requireChallenge(organizationId, challengeId);

        List<String> statusNames = filter.statuses().isEmpty()
                ? ALL_STATUS_NAMES
                : filter.statuses().stream().map(AttemptStatus::name).toList();
        Pageable unsortedPage = PageRequest.of(page.getPageNumber(), page.getPageSize());
        Page<AttemptRepository.StudentLatestAttemptRow> latestPage = filter.studentIds().isEmpty()
                ? attemptRepository.findStudentLatestAttempts(
                        organizationId, courseId, challengeId, statusNames, filter.order().wireValue(), unsortedPage)
                : attemptRepository.findStudentLatestAttemptsForStudents(
                        organizationId, courseId, challengeId, filter.studentIds(),
                        statusNames, filter.order().wireValue(), unsortedPage);
        if (latestPage.isEmpty()) {
            return new PageImpl<>(List.of(), page, latestPage.getTotalElements());
        }

        List<UUID> attemptIds = latestPage.getContent().stream()
                .map(AttemptRepository.StudentLatestAttemptRow::getAttemptId)
                .toList();
        Map<UUID, AttemptEntity> attemptsById = attemptRepository
                .findByOrganizationIdAndIdInAndDeletedAtIsNull(organizationId, attemptIds).stream()
                .collect(Collectors.toMap(AttemptEntity::getId, Function.identity()));
        Map<UUID, AttemptResultEntity> pageResults = resultsOf(attemptIds);
        Map<UUID, AttemptReversalDetailResponse> reversals = outcomeViews.reversalViews(attemptIds);
        boolean practical = challengeRepository.existsByIdAndType(challengeId, ChallengeType.PRACTICAL);
        List<StudentLatestAttemptResponse> content = latestPage.getContent().stream()
                .filter(row -> attemptsById.containsKey(row.getAttemptId()))
                .map(row -> new StudentLatestAttemptResponse(
                        row.getStudentId(),
                        (int) row.getAttemptCount(),
                        toCourseAttemptResponse(
                                attemptsById.get(row.getAttemptId()),
                                pageResults.get(row.getAttemptId()),
                                practical,
                                reversals.get(row.getAttemptId()))))
                .toList();
        return new PageImpl<>(content, page, latestPage.getTotalElements());
    }

    /**
     * Counts the students of a challenge by the state of their latest attempt.
     *
     * <p>Preparing and running attempts are solving, attempts waiting for a correction are pending and
     * closed attempts are finished. Students without attempts are not known to the engine.
     *
     * @param requesterId authenticated requester
     * @param requesterRoles authenticated roles
     * @param organizationId requester's organization; nothing of another one is read
     * @param courseId course cohort identifier
     * @param challengeId challenge identifier
     * @return the students with attempts and how many are solving, pending and finished
     */
    @Transactional(readOnly = true)
    public ChallengeTrackingSummaryResponse getChallengeTrackingSummary(
            UUID requesterId,
            Collection<String> requesterRoles,
            UUID organizationId,
            UUID courseId,
            UUID challengeId) {
        accessPolicy.validateCourseAccess(requesterId, requesterRoles, organizationId, courseId);
        requireChallenge(organizationId, challengeId);

        AttemptRepository.ChallengeTrackingCounts counts = attemptRepository.summarizeChallengeTracking(
                organizationId, courseId, challengeId);
        return new ChallengeTrackingSummaryResponse(
                (int) counts.getStudentsWithAttempts(),
                (int) counts.getSolving(),
                (int) counts.getPending(),
                (int) counts.getFinished());
    }

    private void requireChallenge(UUID organizationId, UUID challengeId) {
        if (challengeRepository.findById(challengeId).filter(found -> found.belongsTo(organizationId)).isEmpty()) {
            throw new ChallengeNotFoundException(challengeId);
        }
    }

    private Map<UUID, AttemptResultEntity> resultsOf(List<UUID> attemptIds) {
        return attemptResultRepository.findByAttemptIdIn(attemptIds).stream().collect(Collectors.toMap(
                AttemptResultEntity::getAttemptId, Function.identity(), (existing, candidate) -> existing));
    }

    // One batch read gives the resolution-time rule of every attempt in the page: practical
    // attempts measure the frozen server time, the rest fall back to the elapsed timestamps.
    private Map<UUID, ChallengeType> challengeTypes(List<AttemptEntity> attempts) {
        List<UUID> challengeIds = attempts.stream().map(AttemptEntity::getChallengeId).distinct().toList();
        return challengeRepository.findAllById(challengeIds).stream()
                .collect(Collectors.toMap(ChallengeEntity::getId, ChallengeEntity::getType));
    }

    private CourseAttemptResponse toCourseAttemptResponse(
            AttemptEntity attempt,
            AttemptResultEntity result,
            boolean practicalChallenge,
            AttemptReversalDetailResponse reversal) {
        Long durationMinutes = ProgressRules.durationMinutes(attempt, practicalChallenge);
        Boolean late = Boolean.TRUE.equals(attempt.getIsLate());

        if (attempt.getClosureReason() != null) {
            return new CourseAttemptResponse(
                    attempt.getId(), attempt.getStudentId(), attempt.getCourseId(), attempt.getChallengeId(),
                    attempt.getAttemptNumber(), attempt.getStatus(), attempt.getStartedAt(), attempt.getSubmittedAt(),
                    attempt.getCompletedAt(), durationMinutes, null, null, null, late, attempt.getClosureReason(),
                    reversal);
        }

        BigDecimal score = result == null ? null : result.getScore();
        AcademicResultStatus verdict = result == null ? null : result.getStatus();

        return new CourseAttemptResponse(
                attempt.getId(), attempt.getStudentId(), attempt.getCourseId(), attempt.getChallengeId(),
                attempt.getAttemptNumber(), attempt.getStatus(), attempt.getStartedAt(), attempt.getSubmittedAt(),
                attempt.getCompletedAt(), durationMinutes, score, score, verdict, late, null, reversal);
    }
}
