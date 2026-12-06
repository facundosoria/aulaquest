package ar.edu.utn.frc.tup.p4.progress.service;

import ar.edu.utn.frc.tup.p4.progress.model.CountedAttemptRule;
import ar.edu.utn.frc.tup.p4.progress.service.ChallengeScoreResolver.ChallengeScore;
import ar.edu.utn.frc.tup.p4.progress.service.ProgressProjectionService.AttemptHistory;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptDetailResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptLiquidationConfirmationResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptLiquidationRejectionResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptRectificationSummaryResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptReversalDetailResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseProgressPageResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.StudentChallengeProgressResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeProgressEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParametersProvider;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Assembles progress catalog and attempt-history responses. */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class ProgressQueries {
    /** Global published catalog and challenge-type queries. */
    private final ChallengeRepository challengeRepository;
    /** Current-version lookup for catalog display and retry budgets. */
    private final ChallengeVersionRepository challengeVersionRepository;
    /** Course-scoped attempt history. */
    private final AttemptRepository attemptRepository;
    /** Academic result lookup for score and verdict mapping. */
    private final AttemptResultRepository attemptResultRepository;
    /** Progress-specific requester and course authorization. */
    private final ProgressAccessPolicy accessPolicy;
    /** Single owner of the counted-score rule applied to every progress view. */
    private final ChallengeScoreResolver challengeScoreResolver;
    /** Synchronous projection recalculation owned by its own transaction boundary. */
    private final ProgressProjectionService projectionService;
    /** Accounting and reversal outcomes attached to attempt history items. */
    private final AttemptOutcomeViews outcomeViews;
    /** Keeps preliminary manual results private until grading completes. */
    private final ProgressResultVisibility resultVisibility;
    /** Cohort-effective retry ceiling, read at most once per progress request. */
    private final CourseParametersProvider courseParameters;
    /** Read and write transaction policies of the progress page. */
    private final ProgressTransactions transactions;

    /**
     * Lists the global published challenge catalog and refreshes its course projections.
     *
     * <p>The cohort ceiling is resolved outside both transactions: a Courses read must never hold
     * a database connection. It is read only when at least one challenge of the page has a current
     * version and no NORMAL attempt, so a fully started page does not depend on that read.
     *
     * @param requesterId authenticated requester
     * @param requesterRoles authenticated roles
     * @param organizationId requester's organization; nothing of another one is read
     * @param courseId course context
     * @param targetStudentId optional target student
     * @param pageable page request
     * @return paged challenge progress
     */
    public CourseProgressPageResponse getCourseProgress(
            UUID requesterId,
            Collection<String> requesterRoles,
            UUID organizationId,
            UUID courseId,
            UUID targetStudentId,
            Pageable pageable) {
        CourseProgressRead read = transactions.read(transactionStatus ->
                readCourseProgress(requesterId, requesterRoles, organizationId, courseId, targetStudentId, pageable));
        Integer cohortRetryCeiling = read.needsCohortRetryCeiling()
                ? courseParameters.forCourse(courseId, organizationId).maxRetries()
                : null;
        List<RefreshedProjection> projections = transactions.write(transactionStatus ->
                refreshProjections(read, cohortRetryCeiling, requesterId));
        return courseProgressResponse(read, projections);
    }

    private CourseProgressRead readCourseProgress(
            UUID requesterId,
            Collection<String> requesterRoles,
            UUID organizationId,
            UUID courseId,
            UUID targetStudentId,
            Pageable pageable) {
        UUID studentId = accessPolicy.resolveStudent(requesterId, requesterRoles, organizationId, courseId, targetStudentId);
        boolean studentRequester = requesterRoles != null && requesterRoles.contains("ROLE_STUDENT");
        Page<ChallengeEntity> challengePage = challengeRepository
                .findByOrganizationIdAndStatusAndArchivedAtIsNullOrderByCreatedAtDescIdDesc(
                        organizationId, ChallengeStatus.PUBLISHED, pageable);
        Map<UUID, ChallengeVersionEntity> currentVersions = currentVersions(challengePage.getContent());
        List<UUID> challengeIds = challengePage.stream().map(ChallengeEntity::getId).toList();
        Map<UUID, AttemptHistory> histories = projectionService.histories(organizationId, studentId, challengeIds, courseId);
        List<CourseProgressEntry> entries = new ArrayList<>();
        boolean needsCohortRetryCeiling = false;
        for (ChallengeEntity challenge : challengePage.getContent()) {
            UUID challengeId = challenge.getId();
            ChallengeVersionEntity currentVersion = currentVersions.get(challengeId);
            // One read of the attempts and their results feeds both the projection and the scores.
            AttemptHistory history = histories.get(challengeId);
            needsCohortRetryCeiling |= currentVersion != null
                    && !ProgressRules.hasStartedSeries(history.attempts());
            entries.add(new CourseProgressEntry(challenge, currentVersion, history));
        }
        return new CourseProgressRead(
                courseId, studentId, studentRequester, challengePage, entries, needsCohortRetryCeiling);
    }

    private List<RefreshedProjection> refreshProjections(
            CourseProgressRead read,
            Integer cohortRetryCeiling,
            UUID requesterId) {
        List<RefreshedProjection> projections = new ArrayList<>();
        List<UUID> challengeIds = read.entries().stream().map(CourseProgressEntry::challengeId).toList();
        Map<UUID, AttemptHistory> histories = challengeIds.isEmpty() ? Map.of() : projectionService.lockedHistories(
                read.entries().getFirst().challenge().getOrganizationId(), read.studentId(), challengeIds, read.courseId());
        Map<UUID, ChallengeProgressEntity> stored = challengeIds.isEmpty() ? Map.of()
                : projectionService.storedProjections(read.entries().getFirst().challenge().getOrganizationId(),
                        read.studentId(), challengeIds, read.courseId());
        for (CourseProgressEntry entry : read.entries()) {
            // The history is read again under the projection scope lock, so a concurrent writer
            // cannot leave this projection stale.
            AttemptHistory locked = histories.get(entry.challengeId());
            Integer seriesRetries = ProgressRules.seriesRetries(
                    locked.attempts(),
                    entry.version() == null ? null : entry.version().getRetries(),
                    cohortRetryCeiling);
            projections.add(new RefreshedProjection(
                    projectionService.refresh(
                            read.studentId(), entry.challenge(), read.courseId(), requesterId,
                            locked, seriesRetries, Optional.ofNullable(stored.get(entry.challengeId()))),
                    locked));
        }
        return projections;
    }

    private CourseProgressPageResponse courseProgressResponse(
            CourseProgressRead read, List<RefreshedProjection> refreshed) {
        List<StudentChallengeProgressResponse> content = new ArrayList<>();
        Map<UUID, ChallengeVersionEntity> pinned = resultVisibility.versionsOf(refreshed.stream()
                .flatMap(entry -> entry.history().attempts().stream()).toList());
        for (int index = 0; index < read.entries().size(); index++) {
            CourseProgressEntry entry = read.entries().get(index);
            ChallengeProgressEntity projection = refreshed.get(index).projection();
            // The scores read the history the projection was built from, so both stay consistent.
            AttemptHistory locked = refreshed.get(index).history();
            List<AttemptEntity> gradeAttempts = locked.gradeAttempts();
            ChallengeScore scores = challengeScoreResolver.resolveWithVersions(
                    gradeAttempts, locked.gradeResults(),
                    CountedAttemptRule.from(entry.version() == null ? null : entry.version().getCountedAttempt()),
                    read.studentRequester(), pinned);
            String title = entry.version() == null
                    ? "Challenge " + entry.challengeId() : entry.version().getTitle();
            content.add(new StudentChallengeProgressResponse(
                    entry.challengeId(), title,
                    ProgressRules.disclosedStatus(projection.getStatus(), scores.hasHiddenAttempts()),
                    projection.getAttemptsUsed(), projection.getAttemptsLeft(),
                    scores.bestScore(), scores.countedScore()));
        }
        Page<ChallengeEntity> page = read.page();
        return new CourseProgressPageResponse(
                read.courseId(), read.studentId(), content, page.getNumber(), page.getSize(),
                page.getTotalElements(), page.getTotalPages());
    }

    /**
     * Reads the ordered attempt history for one student and course context.
     *
     * @param requesterId authenticated requester
     * @param requesterRoles authenticated roles
     * @param organizationId requester's organization; nothing of another one is read
     * @param challengeId challenge whose attempts are requested
     * @param courseId course context
     * @param targetStudentId optional target student
     * @return ordered attempt history
     */
    @Transactional(readOnly = true)
    public List<AttemptDetailResponse> getChallengeAttemptHistory(
            UUID requesterId,
            Collection<String> requesterRoles,
            UUID organizationId,
            UUID challengeId,
            UUID courseId,
            UUID targetStudentId) {
        UUID studentId = accessPolicy.resolveStudent(requesterId, requesterRoles, organizationId, courseId, targetStudentId);
        Optional<ChallengeEntity> challenge = challengeRepository.findById(challengeId);
        if (challenge.isPresent() && !challenge.get().belongsTo(organizationId)) {
            // Another organization's challenge has no history to show, like a missing one.
            return List.of();
        }
        boolean practicalChallenge = challenge.map(found -> ChallengeType.PRACTICAL == found.getType()).orElse(false);
        List<AttemptEntity> attempts = attemptRepository
                .findByOrganizationIdAndStudentIdAndChallengeIdAndCourseCohortIdOrderByAttemptNumberAsc(
                        organizationId, studentId, challengeId, courseId);
        return historyDetails(attempts, requesterRoles, attempt -> practicalChallenge);
    }

    /** Builds history items, hiding results that are not visible to the requester yet.
     * @param attempts attempts to describe, in the order they are returned
     * @param requesterRoles authenticated roles
     * @param practicalChallenge whether an attempt belongs to a practical challenge
     * @return one history item per attempt
     */
    public List<AttemptDetailResponse> historyDetails(
            List<AttemptEntity> attempts, Collection<String> requesterRoles,
            Predicate<AttemptEntity> practicalChallenge) {
        if (attempts.isEmpty()) {
            return List.of();
        }
        Set<UUID> hiddenAttempts = resultVisibility.hiddenAttempts(attempts,
                requesterRoles != null && requesterRoles.contains("ROLE_STUDENT"));
        List<UUID> attemptIds = attempts.stream().map(AttemptEntity::getId).toList();
        Map<UUID, AttemptResultEntity> resultsByAttemptId = attemptResultRepository.findByAttemptIdIn(attemptIds)
                .stream().collect(Collectors.toMap(AttemptResultEntity::getAttemptId, Function.identity()));
        Map<UUID, AttemptLiquidationRejectionResponse> rejectionsByAttemptId = outcomeViews.rejectionViews(attemptIds);
        Map<UUID, AttemptLiquidationConfirmationResponse> confirmationsByAttemptId =
                outcomeViews.confirmationViews(attemptIds);
        Map<UUID, AttemptReversalDetailResponse> reversalsByAttemptId = outcomeViews.reversalViews(attemptIds);
        Map<UUID, AttemptRectificationSummaryResponse> rectificationsByAttemptId =
                outcomeViews.rectificationViews(attemptIds);

        return attempts.stream()
                .map(attempt -> {
                    AttemptResultEntity result = hiddenAttempts.contains(attempt.getId())
                            ? null
                            : resultsByAttemptId.get(attempt.getId());
                    return AttemptDetails.of(attempt, result,
                            practicalChallenge.test(attempt), new AttemptOutcomes(
                                    rejectionsByAttemptId.get(attempt.getId()),
                                    confirmationsByAttemptId.get(attempt.getId()),
                                    reversalsByAttemptId.get(attempt.getId()),
                                    rectificationsByAttemptId.get(attempt.getId())));
                })
                .toList();
    }

    /**
     * One challenge of a progress page and the history read for it.
     *
     * @param challenge challenge of the page; its organization owns the projection
     * @param version current academic version, or null when the challenge has none
     * @param history attempts and normal results of the student at the challenge
     */
    private record CourseProgressEntry(
            ChallengeEntity challenge, ChallengeVersionEntity version, AttemptHistory history) {

        private UUID challengeId() {
            return challenge.getId();
        }
    }

    /**
     * A stored projection and the history read under the lock that produced it.
     *
     * @param projection projection stored for the challenge
     * @param history attempts and normal results read after the projection scope lock
     */
    private record RefreshedProjection(ChallengeProgressEntity projection, AttemptHistory history) {
    }

    /**
     * Everything the progress page reads before resolving the cohort ceiling.
     *
     * @param courseId course context
     * @param studentId student whose progress is reported
     * @param studentRequester whether the caller sees the answer as the student
     * @param page challenge page that produced the entries
     * @param entries one entry per challenge of the page
     * @param needsCohortRetryCeiling whether at least one series has not started yet
     */
    private record CourseProgressRead(
            UUID courseId,
            UUID studentId,
            boolean studentRequester,
            Page<ChallengeEntity> page,
            List<CourseProgressEntry> entries,
            boolean needsCohortRetryCeiling) {
    }

    private Map<UUID, ChallengeVersionEntity> currentVersions(List<ChallengeEntity> page) {
        List<UUID> versioned = page.stream()
                .filter(challenge -> challenge.getCurrentVersion() != null)
                .map(ChallengeEntity::getId)
                .toList();
        if (versioned.isEmpty()) {
            return Map.of();
        }
        return challengeVersionRepository.findCurrentVersionsOf(versioned).stream()
                .collect(Collectors.toMap(
                        ChallengeVersionEntity::getChallengeId,
                        Function.identity(),
                        (existing, candidate) -> existing));
    }
}
