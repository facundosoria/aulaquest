package ar.edu.utn.frc.tup.p4.progress.service;

import ar.edu.utn.frc.tup.p4.progress.model.AttemptHistoryQuery;
import ar.edu.utn.frc.tup.p4.progress.model.ChallengeGrade;
import ar.edu.utn.frc.tup.p4.progress.model.CountedAttemptRule;
import ar.edu.utn.frc.tup.p4.progress.model.CourseGrade;
import ar.edu.utn.frc.tup.p4.progress.model.CourseGradeFilters;
import ar.edu.utn.frc.tup.p4.progress.model.CourseGradePolicy;
import ar.edu.utn.frc.tup.p4.progress.model.CourseGradeSummary;
import ar.edu.utn.frc.tup.p4.progress.model.CourseGradeSummary.ChallengeAggregationInput;
import ar.edu.utn.frc.tup.p4.progress.service.AttemptHistoryPaging.CandidateChallenge;
import ar.edu.utn.frc.tup.p4.progress.service.AttemptHistoryPaging.PagedSelection;
import ar.edu.utn.frc.tup.p4.progress.service.ChallengeScoreResolver.ChallengeScore;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptDetailResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.AttemptHistorySummaryResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeBreakdownResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeChallengeResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeMatrixCellResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeMatrixChallengeResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeMatrixResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeMatrixRowResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeSummaryResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradesResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.StudentAttemptHistoryResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeProgressStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ClosureReason;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CourseGradeRule;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository.CourseChallengeFlag;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParametersProvider;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Assembles the course grade views from attempt facts and challenge metadata.
 *
 * <p>A whole cohort answers with a fixed number of batch reads: the students of the request, their
 * attempts, the academic results of those attempts, the challenges of the course, their current
 * versions and the versions the attempts pin. Nothing is recomputed per student and nothing is
 * written: the engine owns attempt facts, so the grade is derived on every read instead of being
 * projected, which keeps it consistent with {@code /progress} by construction.
 *
 * <p>The engine does not store which challenges belong to a cohort nor its roster. A request may
 * hand both in through {@link CourseGradeFilters}; when it does not, the view answers for the
 * challenges attempted in the course and for the students that hold those attempts.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class CourseGradeQueries {
    /** Weight every challenge carries until the course team confirms weighted averages. */
    private static final BigDecimal DEFAULT_WEIGHT = new BigDecimal("1.00");
    /** Numbered attempts precede other categories, which keep a stable chronological order. */
    private static final Comparator<AttemptEntity> ATTEMPT_ORDER = Comparator.comparing(
            AttemptEntity::getAttemptNumber, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(AttemptEntity::getStartedAt, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(AttemptEntity::getId);

    /** Challenge identity, type and lifecycle. */
    private final ChallengeRepository challengeRepository;
    /** Current academic versions for titles, thresholds and retry budgets. */
    private final ChallengeVersionRepository challengeVersionRepository;
    /** Course and student scoped attempt reads. */
    private final AttemptRepository attemptRepository;
    /** Academic results of the attempts under review. */
    private final AttemptResultRepository attemptResultRepository;
    /** Course access rules for staff and students. */
    private final ProgressAccessPolicy accessPolicy;
    /** Single owner of the counted-score rule applied to every grade view. */
    private final ChallengeScoreResolver challengeScoreResolver;
    /** Configured default aggregation rule and course approval threshold. */
    private final CourseGradePolicy policy;
    /** Cohort-effective retry ceiling, read at most once per grade request. */
    private final CourseParametersProvider courseParameters;
    /** Read transaction policy of the grade scope. */
    private final ProgressTransactions transactions;

    /**
     * Reads the final grade of every student the request considers.
     *
     * @param requesterId authenticated requester
     * @param requesterRoles authenticated roles
     * @param organizationId requester's organization; nothing of another one is read
     * @param courseId course cohort identifier
     * @param filters optional student, challenge and rule scope
     * @return the final grades of the commission
     */
    public CourseGradesResponse getCourseGrades(
            UUID requesterId,
            Collection<String> requesterRoles,
            UUID organizationId,
            UUID courseId,
            CourseGradeFilters filters) {
        accessPolicy.validateCourseAccess(requesterId, requesterRoles, organizationId, courseId);
        return courseGrades(organizationId, courseId, filters);
    }

    /**
     * Reads the final grade of every student the request considers, for a service caller.
     *
     * <p>A service has no course assignment to check: the course must belong to the caller's
     * organization, as for an administrator. The grades are the ones a professor reads for the
     * same course and filters.
     *
     * @param organizationId caller's organization; nothing of another one is read
     * @param courseId course cohort identifier
     * @param filters optional student, challenge and rule scope
     * @return the final grades of the commission
     */
    public CourseGradesResponse getCourseGradesForService(
            UUID organizationId,
            UUID courseId,
            CourseGradeFilters filters) {
        accessPolicy.validateServiceCourseAccess(organizationId, courseId);
        return courseGrades(organizationId, courseId, filters);
    }

    private CourseGradesResponse courseGrades(UUID organizationId, UUID courseId, CourseGradeFilters filters) {
        GradeScope scope = loadScope(organizationId, courseId, filters, false, null);
        Integer cohortRetryCeiling = cohortRetryCeiling(scope, organizationId);
        List<CourseGradeResponse> content = scope.studentIds().stream()
                .map(studentId -> gradeResponse(scope, studentId, cohortRetryCeiling))
                .toList();
        return new CourseGradesResponse(
                courseId, LocalDateTime.now(), scope.rule(), scope.approvalThreshold(), content, scope.rosterTotal());
    }

    /**
     * Reads a summarized view of grades, outcomes and challenge metrics for the course.
     *
     * @param requesterId authenticated requester
     * @param requesterRoles authenticated roles
     * @param organizationId requester's organization; nothing of another one is read
     * @param courseId course cohort identifier
     * @param filters optional student, challenge and rule scope
     * @return the cohort grade summary
     */
    public CourseGradeSummaryResponse getCourseGradeSummary(
            UUID requesterId,
            Collection<String> requesterRoles,
            UUID organizationId,
            UUID courseId,
            CourseGradeFilters filters) {
        accessPolicy.validateCourseAccess(requesterId, requesterRoles, organizationId, courseId);
        // The summary covers the whole cohort one block of students at a time (06-H8). The roster is
        // read once, so a student who starts meanwhile cannot shift an OFFSET page and skip another.
        // A long explicit list is cut into blocks too, so no single IN carries more than one block.
        boolean inferredRoster = filters.studentIds().isEmpty();
        List<List<UUID>> blocks = rosterBlocks(
                inferredRoster ? attemptRepository.findDistinctStudentIdsByCourseId(organizationId, courseId)
                        : filters.studentIds(),
                filters.rosterSize());
        GradeScope scope = loadScope(organizationId, courseId, filters.withStudentIds(blocks.getFirst()), false, null);

        List<CourseGrade> studentGrades = new ArrayList<>();
        Map<UUID, List<ChallengeGrade>> studentGradesByChallenge = scope.challengeIds().stream()
                .collect(Collectors.toMap(id -> id, id -> new ArrayList<>()));
        Map<UUID, List<AttemptEntity>> allAttemptsByChallenge = new HashMap<>();
        // The challenge columns are the course's, so every block shares the first block's columns.
        for (int next = 0; next < blocks.size(); next++) {
            GradeScope page = next == 0 ? scope
                    : loadScope(organizationId, courseId, filters.withStudentIds(blocks.get(next)), false, null);
            summarizePage(page, cohortRetryCeiling(page, organizationId), studentGrades, studentGradesByChallenge,
                    allAttemptsByChallenge);
        }

        List<ChallengeAggregationInput> challengeInputs = scope.challengeIds().stream()
                .map(challengeId -> {
                    ChallengeVersionEntity version = scope.currentVersions().get(challengeId);
                    String title = version == null ? null : version.getTitle();
                    Boolean mandatory = scope.mandatoryByChallenge().get(challengeId);
                    List<ChallengeGrade> gradesForChallenge = studentGradesByChallenge.getOrDefault(challengeId, List.of());
                    List<AttemptEntity> attemptsForChallenge = allAttemptsByChallenge.getOrDefault(challengeId, List.of());

                    Map<UUID, Long> attemptDurationsById = attemptsForChallenge.stream()
                            .filter(a -> a.getResolutionDurationSeconds() != null)
                            .collect(Collectors.toMap(AttemptEntity::getId, AttemptEntity::getResolutionDurationSeconds, (a, b) -> a));

                    int annulledAttempts = (int) attemptsForChallenge.stream()
                            .filter(ProgressRules::countsForGrade)
                            .filter(a -> Boolean.TRUE.equals(a.getStaffAnnulled()))
                            .filter(a -> ClosureReason.CANCELLED.name().equals(a.getClosureReason()))
                            .count();

                    return new ChallengeAggregationInput(
                            challengeId, title, mandatory, gradesForChallenge, attemptDurationsById, annulledAttempts);
                })
                .toList();

        return CourseGradeSummary.calculate(
                courseId,
                scope.rule(),
                scope.approvalThreshold(),
                studentGrades,
                challengeInputs,
                Instant.now(),
                // An explicit roster is the whole answer; only the inferred one misses the not started.
                inferredRoster ? filters.enrolledCount() : null);
    }

    // An empty roster still yields one (empty) block, so the columns are read once.
    private static List<List<UUID>> rosterBlocks(List<UUID> roster, int size) {
        if (roster.isEmpty()) {
            return List.of(List.of());
        }
        List<List<UUID>> blocks = new ArrayList<>();
        for (int from = 0; from < roster.size(); from += size) {
            blocks.add(roster.subList(from, Math.min(from + size, roster.size())));
        }
        return blocks;
    }

    private void summarizePage(GradeScope scope, Integer cohortRetryCeiling, List<CourseGrade> studentGrades,
            Map<UUID, List<ChallengeGrade>> studentGradesByChallenge,
            Map<UUID, List<AttemptEntity>> allAttemptsByChallenge) {
        for (UUID studentId : scope.studentIds()) {
            List<ChallengeGrade> studentChallengeGrades = grades(scope, byChallenge(scope, studentId), cohortRetryCeiling);
            studentGrades.add(CourseGrade.calculate(studentChallengeGrades, scope.rule(), scope.approvalThreshold()));
            for (ChallengeGrade cg : studentChallengeGrades) {
                List<ChallengeGrade> list = studentGradesByChallenge.get(cg.challengeId());
                if (list != null) {
                    list.add(cg);
                }
            }
        }
        scope.attemptsByStudent().values().stream().flatMap(List::stream).forEach(attempt -> allAttemptsByChallenge
                .computeIfAbsent(attempt.getChallengeId(), ignored -> new ArrayList<>()).add(attempt));
    }

    /**
     * Reads the final grade of one student, resolved through the course access rules.
     *
     * @param requesterId authenticated requester
     * @param requesterRoles authenticated roles
     * @param organizationId requester's organization; nothing of another one is read
     * @param courseId course cohort identifier
     * @param targetStudentId student requested, or {@code null} for the requester itself
     * @param filters optional challenge and rule scope
     * @return the student's final grade
     */
    public CourseGradeResponse getStudentGrade(
            UUID requesterId,
            Collection<String> requesterRoles,
            UUID organizationId,
            UUID courseId,
            UUID targetStudentId,
            CourseGradeFilters filters) {
        UUID studentId = accessPolicy.resolveStudent(requesterId, requesterRoles, organizationId, courseId, targetStudentId);
        GradeScope scope = loadScope(organizationId, courseId, filters, isStudent(requesterRoles), studentId);
        return gradeResponse(scope, studentId, cohortRetryCeiling(scope, organizationId));
    }

    /**
     * Reads the grade breakdown of one student, with every challenge and attempt behind the total.
     *
     * @param requesterId authenticated requester
     * @param requesterRoles authenticated roles
     * @param organizationId requester's organization; nothing of another one is read
     * @param courseId course cohort identifier
     * @param targetStudentId student requested, or {@code null} for the requester itself
     * @param filters optional challenge and rule scope
     * @return the student's grade breakdown
     */
    public CourseGradeBreakdownResponse getStudentGradeBreakdown(
            UUID requesterId,
            Collection<String> requesterRoles,
            UUID organizationId,
            UUID courseId,
            UUID targetStudentId,
            CourseGradeFilters filters) {
        UUID studentId = accessPolicy.resolveStudent(requesterId, requesterRoles, organizationId, courseId, targetStudentId);
        GradeScope scope = loadScope(organizationId, courseId, filters, isStudent(requesterRoles), studentId);
        Integer cohortRetryCeiling = cohortRetryCeiling(scope, organizationId);
        Map<UUID, List<AttemptEntity>> attemptsByChallenge = byChallenge(scope, studentId);
        List<ChallengeGrade> grades = grades(scope, attemptsByChallenge, cohortRetryCeiling);
        CourseGrade grade = CourseGrade.calculate(grades, scope.rule(), scope.approvalThreshold());
        Stream<ChallengeGrade> breakdownGrades = grades.stream();
        if (scope.studentRequester()) {
            breakdownGrades = breakdownGrades.sorted(Comparator.comparing(
                    challenge -> latestAttemptCreatedAt(attemptsByChallenge.getOrDefault(challenge.challengeId(), List.of())),
                    Comparator.nullsLast(Comparator.reverseOrder())));
        }
        List<CourseGradeChallengeResponse> challenges = breakdownGrades
                .map(challengeGrade -> challengeResponse(
                        scope, challengeGrade, attemptsByChallenge.getOrDefault(challengeGrade.challengeId(), List.of())))
                .toList();
        return new CourseGradeBreakdownResponse(
                studentId, grade.finalScore(), grade.status(), scope.rule(), scope.approvalThreshold(),
                LocalDateTime.now(), challenges);
    }

    /**
     * Reads the paged attempt history and course-wide summary of the authenticated student.
     *
     * @param requesterId authenticated requester
     * @param requesterRoles authenticated roles
     * @param organizationId requester's organization; nothing of another one is read
     * @param courseId course cohort identifier
     * @param query pagination, filter and focus criteria
     * @return the paged attempt history response
     */
    public StudentAttemptHistoryResponse getOwnAttemptHistory(
            UUID requesterId,
            Collection<String> requesterRoles,
            UUID organizationId,
            UUID courseId,
            AttemptHistoryQuery query) {
        Objects.requireNonNull(query, "query must not be null");
        UUID studentId = accessPolicy.resolveStudent(requesterId, requesterRoles, organizationId, courseId, null);
        GradeScope scope = loadScope(
                organizationId, courseId, CourseGradeFilters.of(null, null, null, null, null),
                isStudent(requesterRoles), studentId);
        Integer cohortRetryCeiling = cohortRetryCeiling(scope, organizationId);
        Map<UUID, List<AttemptEntity>> attemptsByChallenge = byChallenge(scope, studentId);
        List<ChallengeGrade> grades = grades(scope, attemptsByChallenge, cohortRetryCeiling);
        CourseGrade grade = CourseGrade.calculate(grades, scope.rule(), scope.approvalThreshold());

        RewardTotals rewards = computeRewards(grades, attemptsByChallenge);
        LocalDateTime now = LocalDateTime.now();
        AttemptHistorySummaryResponse summary = new AttemptHistorySummaryResponse(
                studentId,
                grade.finalScore(),
                grade.status(),
                scope.rule(),
                scope.approvalThreshold(),
                now,
                grade.challengesTotal(),
                grade.challengesPassed(),
                grade.mandatoryTotal(),
                grade.mandatoryPassed(),
                grade.pendingCorrection(),
                rewards.xp(),
                rewards.coins());

        List<CandidateChallenge> candidates = new ArrayList<>();
        for (ChallengeGrade challengeGrade : grades) {
            List<AttemptEntity> attempts = attemptsByChallenge.getOrDefault(challengeGrade.challengeId(), List.of());
            if (!attempts.isEmpty()) {
                UUID challengeId = challengeGrade.challengeId();
                candidates.add(AttemptHistoryPaging.buildCandidate(
                        challengeId,
                        challengeGrade,
                        scope.challengesById().get(challengeId),
                        scope.currentVersions().get(challengeId),
                        attempts));
            }
        }

        List<CandidateChallenge> filteredAndSorted = AttemptHistoryPaging.filterAndSort(candidates, query);
        PagedSelection<CandidateChallenge> selection = AttemptHistoryPaging.slice(
                filteredAndSorted, query.page(), query.pageSize(), query.challengeId());

        List<CourseGradeChallengeResponse> data = selection.items().stream()
                .map(candidate -> challengeResponse(scope, candidate.grade(), candidate.attempts()))
                .toList();

        return new StudentAttemptHistoryResponse(
                data,
                selection.pagination(),
                summary,
                selection.focus(),
                true,
                now);
    }

    private record RewardTotals(int xp, BigDecimal coins) {
    }

    // Same rule as the per-challenge xp and coins of the breakdown: the reward belongs to the attempt
    // that counts, and a private result is never the counted one, so nothing leaks before it is visible.
    private RewardTotals computeRewards(
            List<ChallengeGrade> grades, Map<UUID, List<AttemptEntity>> attemptsByChallenge) {
        int totalXp = 0;
        BigDecimal totalCoins = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        for (ChallengeGrade grade : grades) {
            AttemptEntity counted = attemptsByChallenge.getOrDefault(grade.challengeId(), List.of()).stream()
                    .filter(attempt -> attempt.getId().equals(grade.countedAttemptId()))
                    .findFirst()
                    .orElse(null);
            if (counted != null && counted.getExperience() != null) {
                totalXp += counted.getExperience();
            }
            if (counted != null && counted.getCoins() != null) {
                totalCoins = totalCoins.add(counted.getCoins());
            }
        }
        return new RewardTotals(totalXp, totalCoins.setScale(2, RoundingMode.HALF_UP));
    }

    /**
     * Reads the whole cohort against the challenges of the course in a single response.
     *
     * @param requesterId authenticated requester
     * @param requesterRoles authenticated roles
     * @param organizationId requester's organization; nothing of another one is read
     * @param courseId course cohort identifier
     * @param filters optional student, challenge and rule scope
     * @return the cohort matrix
     */
    public CourseGradeMatrixResponse getCourseGradeMatrix(
            UUID requesterId,
            Collection<String> requesterRoles,
            UUID organizationId,
            UUID courseId,
            CourseGradeFilters filters) {
        accessPolicy.validateCourseAccess(requesterId, requesterRoles, organizationId, courseId);
        GradeScope scope = loadScope(organizationId, courseId, filters, false, null);
        Integer cohortRetryCeiling = cohortRetryCeiling(scope, organizationId);
        List<CourseGradeMatrixChallengeResponse> challenges = scope.challengeIds().stream()
                .map(challengeId -> matrixColumn(scope, challengeId))
                .toList();
        List<CourseGradeMatrixRowResponse> rows = scope.studentIds().stream()
                .map(studentId -> matrixRow(scope, studentId, cohortRetryCeiling))
                .toList();
        return new CourseGradeMatrixResponse(
                courseId, LocalDateTime.now(), scope.rule(), scope.approvalThreshold(), challenges, rows,
                scope.rosterTotal());
    }

    private GradeScope loadScope(
            UUID organizationId,
            UUID courseId,
            CourseGradeFilters filters,
            boolean studentRequester,
            UUID studentId) {
        return transactions.read(transactionStatus -> {
            Page<UUID> students = studentId != null
                    ? new PageImpl<>(List.of(studentId))
                    : studentsOf(organizationId, courseId, filters);
            return scope(organizationId, courseId, filters, students, studentRequester);
        });
    }

    // The remote ceiling read happens after the scope transaction closed. A started series never
    // needs it, so a fully attempted grade view keeps working while Courses is unavailable.
    private Integer cohortRetryCeiling(GradeScope scope, UUID organizationId) {
        return scope.needsProspectiveCeiling()
                ? courseParameters.forCourse(scope.courseId(), organizationId).maxRetries()
                : null;
    }

    // One batch read per concern; the page itself is the only thing that depends on the request size.
    private GradeScope scope(
            UUID organizationId,
            UUID courseId,
            CourseGradeFilters filters,
            Page<UUID> students,
            boolean studentRequester) {
        List<UUID> studentIds = students.getContent();
        // The challenges of one course are the matrix columns; the roster page bounds the rows (06-H8).
        Map<UUID, Boolean> courseFlags = attemptRepository.findGradeChallengeFlags(
                organizationId, courseId, filters.challengeIds().isEmpty() ? List.of(courseId) : filters.challengeIds(),
                !filters.challengeIds().isEmpty(), Pageable.unpaged()).stream()
                .collect(Collectors.toMap(
                        CourseChallengeFlag::getChallengeId, CourseChallengeFlag::getMandatory,
                        (current, candidate) -> current || candidate));
        List<AttemptEntity> attempts = studentIds.isEmpty()
                ? List.of()
                : attemptRepository.findGradeAttempts(organizationId, courseId, studentIds,
                        filters.challengeIds().isEmpty() ? List.of(courseId) : filters.challengeIds(),
                        !filters.challengeIds().isEmpty(), Pageable.unpaged());
        Set<UUID> historicalChallenges = studentRequester
                ? attempts.stream().map(AttemptEntity::getChallengeId).collect(Collectors.toSet())
                : courseFlags.keySet();
        List<UUID> requestedChallenges = filters.challengeIds().isEmpty()
                ? List.copyOf(courseFlags.keySet())
                : filters.challengeIds();
        Map<UUID, ChallengeEntity> challengesById = requestedChallenges.isEmpty()
                ? Map.of()
                : challengeRepository.findAllById(requestedChallenges).stream()
                        .filter(challenge -> challenge.belongsTo(organizationId))
                        .filter(challenge -> visibleChallenge(challenge, historicalChallenges))
                        .collect(Collectors.toMap(ChallengeEntity::getId, Function.identity()));
        Map<UUID, ChallengeVersionEntity> currentVersions = challengesById.isEmpty()
                ? Map.of()
                : challengeVersionRepository.findCurrentVersionsOf(List.copyOf(challengesById.keySet())).stream()
                        .collect(Collectors.toMap(
                                ChallengeVersionEntity::getChallengeId,
                                Function.identity(),
                                (existing, candidate) -> existing));
        List<UUID> challengeIds = orderChallenges(challengesById, currentVersions);
        List<UUID> orderedStudents = orderStudents(studentIds);
        Map<UUID, List<AttemptEntity>> attemptsByStudent = groupByStudent(attempts);
        Map<UUID, ChallengeVersionEntity> pinnedVersions = pinnedVersions(attempts);
        CourseGradePolicy effectivePolicy = studentRequester ? policy : new CourseGradePolicy(
                policy.ruleOrDefault(filters.rule()), policy.approvalThresholdOrDefault(filters.approvalThreshold()));
        return new GradeScope(
                challengeIds,
                challengesById,
                currentVersions,
                pinnedVersions,
                orderedStudents,
                attemptsByStudent,
                resultsByAttemptId(attempts),
                maxScores(attempts, pinnedVersions),
                mandatoryByChallenge(filters, challengeIds, courseFlags),
                effectivePolicy.rule(),
                effectivePolicy.approvalThreshold(),
                studentRequester,
                courseId,
                needsProspectiveCeiling(orderedStudents, challengeIds, currentVersions, attemptsByStudent),
                students.getTotalElements());
    }

    // Only a challenge with a current version and a student without a NORMAL attempt needs the
    // cohort ceiling. A started series already froze its allowance on the first NORMAL attempt.
    private static boolean needsProspectiveCeiling(
            List<UUID> studentIds,
            List<UUID> challengeIds,
            Map<UUID, ChallengeVersionEntity> currentVersions,
            Map<UUID, List<AttemptEntity>> attemptsByStudent) {
        Map<UUID, Set<UUID>> normalChallengesByStudent = attemptsByStudent.entrySet().stream()
                .collect(Collectors.toMap(
                        Map.Entry::getKey,
                        entry -> entry.getValue().stream()
                                .filter(ProgressRules::countsTowardBudget)
                                .filter(attempt -> attempt.getAttemptNumber() != null)
                                .map(AttemptEntity::getChallengeId)
                                .collect(Collectors.toSet())));
        return studentIds.stream().anyMatch(studentId ->
                challengeIds.stream().anyMatch(challengeId ->
                        currentVersions.containsKey(challengeId)
                                && !normalChallengesByStudent.getOrDefault(studentId, Set.of())
                                        .contains(challengeId)));
    }

    // Historical archives require an attempt visible to the requester, not just a supplied identifier.
    private boolean visibleChallenge(ChallengeEntity challenge, Set<UUID> historicalChallenges) {
        return (ChallengeStatus.PUBLISHED == challenge.getStatus() && challenge.getArchivedAt() == null)
                || (ChallengeStatus.ARCHIVED == challenge.getStatus() && historicalChallenges.contains(challenge.getId()));
    }

    // Challenges keep a stable alphabetical order so a matrix header and its rows cannot disagree.
    private List<UUID> orderChallenges(
            Map<UUID, ChallengeEntity> challengesById, Map<UUID, ChallengeVersionEntity> currentVersions) {
        return challengesById.keySet().stream()
                .sorted(Comparator
                        .comparing((UUID challengeId) -> Optional.ofNullable(currentVersions.get(challengeId))
                                .map(ChallengeVersionEntity::getTitle)
                                .orElse(""), String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(Function.identity()))
                .toList();
    }

    private List<UUID> orderStudents(List<UUID> studentIds) {
        return studentIds.stream().distinct().sorted().toList();
    }

    private Map<UUID, List<AttemptEntity>> groupByStudent(List<AttemptEntity> attempts) {
        return attempts.stream().collect(Collectors.groupingBy(AttemptEntity::getStudentId));
    }

    private Map<UUID, AttemptResultEntity> resultsByAttemptId(List<AttemptEntity> attempts) {
        List<UUID> attemptIds = attempts.stream().map(AttemptEntity::getId).toList();
        if (attemptIds.isEmpty()) {
            return Map.of();
        }
        return attemptResultRepository.findByAttemptIdIn(attemptIds).stream()
                .collect(Collectors.toMap(
                        AttemptResultEntity::getAttemptId,
                        Function.identity(),
                        (existing, candidate) -> existing));
    }

    private Map<UUID, ChallengeVersionEntity> pinnedVersions(List<AttemptEntity> attempts) {
        List<UUID> versionIds = attempts.stream()
                .map(AttemptEntity::getChallengeVersionId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (versionIds.isEmpty()) {
            return Map.of();
        }
        return challengeVersionRepository.findAllById(versionIds).stream()
                .collect(Collectors.toMap(ChallengeVersionEntity::getId, Function.identity()));
    }

    // The counted score lives in the scale of the version its attempt pinned, not the current one.
    private Map<UUID, Integer> maxScores(
            List<AttemptEntity> attempts, Map<UUID, ChallengeVersionEntity> pinnedVersions) {
        Map<UUID, Integer> maxScores = new HashMap<>();
        for (AttemptEntity attempt : attempts) {
            ChallengeVersionEntity version = pinnedVersions.get(attempt.getChallengeVersionId());
            if (version != null && version.getMaxScore() != null && version.getMaxScore() > 0) {
                maxScores.put(attempt.getId(), version.getMaxScore());
            }
        }
        return maxScores;
    }

    // A caller that reports the mandatory challenges knows every challenge of the course, so the
    // ones it left out are optional. Without that report the only evidence is the flag Roadmap
    // pinned across all course attempts, regardless of the requested students. An untouched
    // challenge stays unknown.
    private Map<UUID, Boolean> mandatoryByChallenge(
            CourseGradeFilters filters, List<UUID> challengeIds, Map<UUID, Boolean> courseFlags) {
        Map<UUID, Boolean> mandatory = new HashMap<>();
        if (!filters.mandatoryChallengeIds().isEmpty()) {
            List<UUID> reported = filters.mandatoryChallengeIds();
            challengeIds.forEach(challengeId -> mandatory.put(challengeId, reported.contains(challengeId)));
            return mandatory;
        }
        return courseFlags;
    }

    // The caller names the students it renders; without a roster the engine covers one page of the
    // students that hold an attempt in the course, and the total tells whether more pages follow.
    private Page<UUID> studentsOf(UUID organizationId, UUID courseId, CourseGradeFilters filters) {
        return filters.studentIds().isEmpty()
                ? attemptRepository.findGradeStudents(organizationId, courseId,
                        PageRequest.of(filters.rosterPage(), filters.rosterSize()))
                : new PageImpl<>(filters.studentIds());
    }

    private CourseGradeResponse gradeResponse(
            GradeScope scope, UUID studentId, Integer cohortRetryCeiling) {
        List<ChallengeGrade> grades = grades(scope, byChallenge(scope, studentId), cohortRetryCeiling);
        CourseGrade grade = CourseGrade.calculate(grades, scope.rule(), scope.approvalThreshold());
        return new CourseGradeResponse(
                studentId, grade.finalScore(), grade.status(), scope.rule(), scope.approvalThreshold(),
                grade.challengesTotal(), grade.challengesPassed(), grade.mandatoryTotal(),
                grade.mandatoryPassed(), grade.pendingCorrection(),
                lastActivity(scope.attemptsByStudent().getOrDefault(studentId, List.of())));
    }

    private CourseGradeMatrixRowResponse matrixRow(
            GradeScope scope, UUID studentId, Integer cohortRetryCeiling) {
        List<ChallengeGrade> grades = grades(scope, byChallenge(scope, studentId), cohortRetryCeiling);
        CourseGrade grade = CourseGrade.calculate(grades, scope.rule(), scope.approvalThreshold());
        List<CourseGradeMatrixCellResponse> cells = grades.stream()
                .map(this::matrixCell)
                .toList();
        return new CourseGradeMatrixRowResponse(studentId, grade.finalScore(), grade.status(), cells);
    }

    private CourseGradeMatrixChallengeResponse matrixColumn(GradeScope scope, UUID challengeId) {
        ChallengeEntity challenge = scope.challengesById().get(challengeId);
        ChallengeVersionEntity version = scope.currentVersions().get(challengeId);
        return new CourseGradeMatrixChallengeResponse(
                challengeId,
                version == null ? null : version.getTitle(),
                challenge == null ? null : challenge.getType(),
                scope.mandatoryByChallenge().get(challengeId),
                DEFAULT_WEIGHT,
                version == null ? null : version.getApprovalThreshold());
    }

    private CourseGradeMatrixCellResponse matrixCell(ChallengeGrade grade) {
        return new CourseGradeMatrixCellResponse(
                grade.challengeId(), grade.countedScore(), grade.countedAttemptId(), grade.verdict(),
                grade.status(), grade.attemptsUsed(), grade.late(), grade.pendingCorrection());
    }

    private CourseGradeChallengeResponse challengeResponse(
            GradeScope scope, ChallengeGrade grade, List<AttemptEntity> attempts) {
        UUID challengeId = grade.challengeId();
        ChallengeEntity challenge = scope.challengesById().get(challengeId);
        ChallengeVersionEntity version = scope.currentVersions().get(challengeId);
        // The rewards belong to the attempt that counts: an attempt whose result stays private is
        // never the counted one, so masking the score also masks what it paid.
        AttemptEntity counted = attempts.stream()
                .filter(attempt -> attempt.getId().equals(grade.countedAttemptId()))
                .findFirst()
                .orElse(null);
        return new CourseGradeChallengeResponse(
                challengeId,
                version == null ? null : version.getTitle(),
                challenge == null ? null : challenge.getType(),
                grade.mandatory(),
                DEFAULT_WEIGHT,
                version == null ? null : version.getApprovalThreshold(),
                grade.bestScore(),
                grade.countedScore(),
                grade.countedAttemptId(),
                grade.verdict(),
                counted == null ? null : counted.getExperience(),
                counted == null ? null : counted.getCoins(),
                grade.status(),
                grade.attemptsUsed(),
                grade.attemptsLeft(),
                grade.pendingCorrection(),
                grade.late(),
                attemptDetails(scope, challengeId, attempts));
    }

    private LocalDateTime latestAttemptCreatedAt(List<AttemptEntity> attempts) {
        return attempts.stream().map(AttemptEntity::getCreatedAt).filter(Objects::nonNull)
                .max(Comparator.naturalOrder()).orElse(null);
    }

    private Map<UUID, List<AttemptEntity>> byChallenge(GradeScope scope, UUID studentId) {
        return scope.attemptsByStudent().getOrDefault(studentId, List.of()).stream()
                .collect(Collectors.groupingBy(AttemptEntity::getChallengeId));
    }

    private List<ChallengeGrade> grades(
            GradeScope scope,
            Map<UUID, List<AttemptEntity>> attemptsByChallenge,
            Integer cohortRetryCeiling) {
        List<ChallengeGrade> grades = new ArrayList<>();
        for (UUID challengeId : scope.challengeIds()) {
            grades.add(grade(
                    scope, challengeId, attemptsByChallenge.getOrDefault(challengeId, List.of()),
                    cohortRetryCeiling));
        }
        return grades;
    }

    // Mirrors ProgressProjectionService: the retry budget and the counted-attempt rule follow the
    // current version, so /progress and the grade views report the same number for the same
    // student and challenge.
    private ChallengeGrade grade(
            GradeScope scope,
            UUID challengeId,
            List<AttemptEntity> storedAttempts,
            Integer cohortRetryCeiling) {
        List<AttemptEntity> attempts = storedAttempts.stream()
                .sorted(ATTEMPT_ORDER)
                .toList();
        List<AttemptEntity> normalAttempts = attempts.stream()
                .filter(ProgressRules::countsTowardBudget)
                .toList();
        // The grade reads every grade-counting attempt, including LLM ones that spend no budget.
        List<AttemptEntity> gradeAttempts = attempts.stream()
                .filter(ProgressRules::countsAsAttemptUsed)
                .toList();
        List<AttemptResultEntity> normalResults = gradeAttempts.stream()
                .map(attempt -> scope.resultsByAttemptId().get(attempt.getId()))
                .filter(Objects::nonNull)
                .toList();
        ChallengeVersionEntity version = scope.currentVersions().get(challengeId);
        ChallengeScore score = challengeScoreResolver.resolveWithVersions(
                gradeAttempts, normalResults,
                CountedAttemptRule.from(version == null ? null : version.getCountedAttempt()),
                scope.studentRequester(), scope.pinnedVersions());
        int attemptsUsed = normalAttempts.size();
        int attemptsLeft = ProgressRules.attemptsLeft(
                ProgressRules.seriesRetries(
                        attempts,
                        version == null ? null : version.getRetries(),
                        cohortRetryCeiling),
                attemptsUsed);
        ChallengeProgressStatus status = ProgressRules.disclosedStatus(
                ProgressRules.status(attemptsUsed, attemptsLeft, attempts, normalResults),
                score.hasHiddenAttempts());
        AttemptResultEntity countedResult = score.countedAttemptId() == null
                ? null : scope.resultsByAttemptId().get(score.countedAttemptId());
        boolean late = score.countedAttemptId() != null && attempts.stream()
                .anyMatch(attempt -> attempt.getId().equals(score.countedAttemptId())
                        && Boolean.TRUE.equals(attempt.getIsLate()));
        return new ChallengeGrade(
                challengeId,
                scope.mandatoryByChallenge().get(challengeId),
                score.bestScore(),
                score.countedScore(),
                score.countedAttemptId(),
                countedResult == null ? null : countedResult.getStatus(),
                status,
                attemptsUsed,
                attemptsLeft,
                attempts.stream().anyMatch(
                        attempt -> ProgressRules.PENDING_CORRECTION_STATES.contains(attempt.getStatus())),
                late,
                scope.maxScoreByAttemptId().getOrDefault(score.countedAttemptId(), ChallengeGrade.DEFAULT_MAX_SCORE));
    }

    private List<AttemptDetailResponse> attemptDetails(
            GradeScope scope, UUID challengeId, List<AttemptEntity> attempts) {
        if (attempts.isEmpty()) {
            return List.of();
        }
        ChallengeEntity challenge = scope.challengesById().get(challengeId);
        boolean practical = challenge != null && ChallengeType.PRACTICAL == challenge.getType();
        Set<UUID> hidden = challengeScoreResolver.hiddenAttempts(attempts, scope.studentRequester(), scope.pinnedVersions());
        return attempts.stream()
                .sorted(ATTEMPT_ORDER)
                .map(attempt -> AttemptDetails.of(
                        attempt,
                        hidden.contains(attempt.getId()) ? null : scope.resultsByAttemptId().get(attempt.getId()),
                        practical,
                        AttemptOutcomes.NONE))
                .toList();
    }

    private LocalDateTime lastActivity(List<AttemptEntity> attempts) {
        return attempts.stream()
                .flatMap(attempt -> Stream.of(
                        attempt.getStartedAt(), attempt.getSubmittedAt(), attempt.getCompletedAt()))
                .filter(Objects::nonNull)
                .max(LocalDateTime::compareTo)
                .orElse(null);
    }

    private static boolean isStudent(Collection<String> roles) {
        return roles != null && roles.contains("ROLE_STUDENT");
    }

    /** Everything the views need, read once per request.
     * @param challengeIds challenges of the course, in the order every view reports them
     * @param challengesById challenges indexed by identity
     * @param currentVersions current academic version of every challenge, indexed by challenge identity
     * @param pinnedVersions immutable academic versions indexed by identity
     * @param studentIds students the answer covers, ordered by identity
     * @param attemptsByStudent attempts of every student, indexed by student identity
     * @param resultsByAttemptId academic results indexed by attempt identity
     * @param maxScoreByAttemptId score scale of the version each attempt pinned, indexed by attempt identity
     * @param mandatoryByChallenge reported or pinned obligatoriness, indexed by challenge identity
     * @param rule aggregation rule applied to the counted scores
     * @param approvalThreshold course approval threshold applied
     * @param studentRequester whether the caller sees the answer as the student
     * @param courseId course cohort shared by every challenge of the request
     * @param needsProspectiveCeiling whether a challenge with a current version has no NORMAL attempt
     * @param rosterTotal students of the whole scope, across every roster page
     */
    private record GradeScope(
            List<UUID> challengeIds,
            Map<UUID, ChallengeEntity> challengesById,
            Map<UUID, ChallengeVersionEntity> currentVersions,
            Map<UUID, ChallengeVersionEntity> pinnedVersions,
            List<UUID> studentIds,
            Map<UUID, List<AttemptEntity>> attemptsByStudent,
            Map<UUID, AttemptResultEntity> resultsByAttemptId,
            Map<UUID, Integer> maxScoreByAttemptId,
            Map<UUID, Boolean> mandatoryByChallenge,
            CourseGradeRule rule,
            int approvalThreshold,
            boolean studentRequester,
            UUID courseId,
            boolean needsProspectiveCeiling,
            long rosterTotal) {
    }
}
