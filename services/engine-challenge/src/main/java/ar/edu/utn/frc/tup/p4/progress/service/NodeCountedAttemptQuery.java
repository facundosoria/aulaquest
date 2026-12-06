package ar.edu.utn.frc.tup.p4.progress.service;

import ar.edu.utn.frc.tup.p4.attempts.service.NodeParameterRules;
import ar.edu.utn.frc.tup.p4.progress.model.CountedAttemptRule;
import ar.edu.utn.frc.tup.p4.progress.service.ChallengeScoreResolver.ChallengeScore;
import ar.edu.utn.frc.tup.p4.shared.api.progress.NodeCountedAttemptResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CountedAttempt;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.NodeAttemptState;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParametersProvider;
import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;

/**
 * Resolves the attempt that represents a roadmap node for one student (#316).
 *
 * <p>Roadmap asks for the attempt behind a node to offer "Ver feedback" on it, and for the attempts
 * left to offer "Repetir" only when the engine would accept another attempt. The counted attempt
 * follows the challenge rule ({@code BEST}, {@code LAST} or {@code FIRST_PASSED}) through
 * {@link ChallengeScoreResolver}, the same owner the grade views use, so the node and the grade can
 * never disagree. Only the attempts of the node are candidates: a challenge shown in two nodes of
 * a course is resolved per node. The retry budget belongs to the challenge in the course, so the
 * attempts left count every node. This is a read: it never opens an attempt.
 */
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class NodeCountedAttemptQuery {
    /** Role a student caller carries. */
    private static final String STUDENT_ROLE = "ROLE_STUDENT";
    /** Attempt states that are still being solved. */
    private static final Set<AttemptStatus> SOLVING_STATES = Set.of(AttemptStatus.PROVISIONING, AttemptStatus.STARTED);
    /** Top of the score scale of a version that predates the setting (V30). */
    private static final int DEFAULT_MAX_SCORE = 100;

    /** Attempts of the student. */
    private final AttemptRepository attemptRepository;
    /** Academic results of those attempts. */
    private final AttemptResultRepository attemptResultRepository;
    /** Current version, which owns the rule; the retry budget is frozen by the series. */
    private final ChallengeVersionRepository challengeVersionRepository;
    /** Owning organization of the challenge the node shows. */
    private final ChallengeRepository challengeRepository;
    /** Student self-access and professor course access. */
    private final ProgressAccessPolicy accessPolicy;
    /** Single owner of the counted attempt and its score. */
    private final ChallengeScoreResolver challengeScoreResolver;
    /** Cohort-effective ceiling for a series that has not started yet. */
    private final CourseParametersProvider courseParameters;
    /** Read transaction policy of the node state. */
    private final ProgressTransactions transactions;
    /** Clock used for result embargo deadlines. */
    private final Clock clock;

    /**
     * Reads the attempt that represents the node.
     *
     * <p>The node state is read first and the cohort ceiling is resolved afterwards, outside that
     * read transaction. A started series never needs the ceiling, so its node keeps answering while
     * Courses is unavailable.
     *
     * @param requesterId authenticated requester
     * @param requesterRoles authenticated roles
     * @param organizationId requester's organization; nothing of another one is read
     * @param courseId course cohort of the node
     * @param nodeId roadmap node
     * @param challengeId challenge the node shows
     * @param targetStudentId student requested, or {@code null} for the requester itself
     * @return the node attempt
     */
    public NodeCountedAttemptResponse read(
            UUID requesterId,
            Collection<String> requesterRoles,
            UUID organizationId,
            UUID courseId,
            UUID nodeId,
            UUID challengeId,
            UUID targetStudentId) {
        NodeRead read = transactions.read(transactionStatus -> readNode(
                requesterId, requesterRoles, organizationId, courseId, nodeId, challengeId, targetStudentId));
        Integer cohortRetryCeiling = read.needsProspectiveCeiling()
                ? courseParameters.forCourse(courseId, organizationId).maxRetries()
                : null;
        return response(read, cohortRetryCeiling);
    }

    private NodeRead readNode(
            UUID requesterId,
            Collection<String> requesterRoles,
            UUID organizationId,
            UUID courseId,
            UUID nodeId,
            UUID challengeId,
            UUID targetStudentId) {
        UUID studentId = accessPolicy.resolveStudent(requesterId, requesterRoles, organizationId, courseId, targetStudentId);
        // Another organization's challenge reads exactly like a missing one: no attempts, no version.
        boolean visible = challengeRepository.findById(challengeId)
                .map(challenge -> challenge.belongsTo(organizationId)).orElse(true);
        List<AttemptEntity> attempts = !visible ? List.of() : attemptRepository
                .findByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdOrderByAttemptNumberAsc(
                        organizationId, studentId, challengeId, courseId)
                .stream()
                .filter(attempt -> attempt.getDeletedAt() == null)
                .toList();
        ChallengeVersionEntity version = visible ? currentVersion(challengeId) : null;
        CountedAttempt rule = version == null || version.getCountedAttempt() == null
                ? CountedAttempt.BEST : version.getCountedAttempt();
        List<AttemptEntity> normalAttempts = attempts.stream().filter(ProgressRules::countsForGrade).toList();
        List<AttemptResultEntity> results = normalAttempts.isEmpty() ? List.of()
                : attemptResultRepository.findByAttemptIdIn(
                        normalAttempts.stream().map(AttemptEntity::getId).toList());
        Map<UUID, ChallengeVersionEntity> pinnedVersions = pinnedVersionsOf(normalAttempts);
        return new NodeRead(
                studentId,
                courseId,
                nodeId,
                challengeId,
                rule,
                attempts,
                version == null ? null : version.getRetries(),
                Math.toIntExact(attempts.stream().filter(ProgressRules::countsAsAttemptUsed).count()),
                results,
                pinnedVersions,
                maxScoreOf(version),
                version != null && !ProgressRules.hasStartedSeries(attempts),
                requesterRoles != null && requesterRoles.contains(STUDENT_ROLE));
    }

    private NodeCountedAttemptResponse response(NodeRead read, Integer cohortRetryCeiling) {
        int normalAttemptsUsed = Math.toIntExact(read.attempts().stream()
                .filter(ProgressRules::countsTowardBudget).count());
        int attemptsLeft = ProgressRules.attemptsLeft(
                ProgressRules.seriesRetries(
                        read.attempts(), read.versionRetries(), cohortRetryCeiling),
                normalAttemptsUsed);
        NodeView view = new NodeView(
                read.studentId(), read.courseId(), read.nodeId(), read.challengeId(),
                read.rule(), read.attemptsUsed(), attemptsLeft, read.currentMaxScore());

        List<AttemptEntity> nodeAttempts = read.attempts().stream()
                .filter(attempt -> read.nodeId().equals(attempt.getNodeId()))
                .toList();
        if (nodeAttempts.isEmpty()) {
            boolean historical = read.attempts().stream().anyMatch(attempt -> attempt.getNodeId() == null);
            return view.without(historical ? NodeAttemptState.NO_HISTORICAL_REFERENCE : NodeAttemptState.NO_ATTEMPTS);
        }

        List<AttemptEntity> normalNodeAttempts = nodeAttempts.stream().filter(ProgressRules::countsForGrade).toList();
        ChallengeScore score = challengeScoreResolver.resolveWithVersions(normalNodeAttempts, read.results(),
                CountedAttemptRule.from(read.rule()), read.studentRequester(), read.pinnedVersions());
        if (score.countedAttemptId() == null) {
            NodeAttemptState state = pendingState(nodeAttempts, score);
            Instant resultsVisibleAt = state == NodeAttemptState.RESULTS_HIDDEN
                    ? earliestResultsVisibleAt(normalNodeAttempts, score.hiddenAttempts(), read.pinnedVersions())
                    : null;
            return view.without(state, resultsVisibleAt);
        }
        AcademicResultStatus verdict = read.results().stream()
                .filter(result -> score.countedAttemptId().equals(result.getAttemptId()))
                .map(AttemptResultEntity::getStatus)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
        int maxScore = countedMaxScore(score.countedAttemptId(), normalNodeAttempts, read);
        return view.counted(score.countedAttemptId(), score, verdict, maxScore);
    }

    /**
     * Top of the scale the counted score is on: the one of the version the counted attempt was
     * graded with, which may differ from the current one after an academic edit. A version that
     * predates the setting (V30) graded over 100, whatever the current version says now.
     *
     * @param countedAttemptId attempt that counts
     * @param attempts NORMAL attempts of the node
     * @param read node state
     * @return top of the score scale
     */
    private static int countedMaxScore(UUID countedAttemptId, List<AttemptEntity> attempts, NodeRead read) {
        return attempts.stream()
                .filter(attempt -> countedAttemptId.equals(attempt.getId()))
                .map(AttemptEntity::getChallengeVersionId)
                .filter(Objects::nonNull)
                .map(read.pinnedVersions()::get)
                .filter(Objects::nonNull)
                .map(NodeCountedAttemptQuery::maxScoreOf)
                .findFirst()
                .orElse(DEFAULT_MAX_SCORE);
    }

    /**
     * Versions the attempts were graded with, read once.
     *
     * @param attempts NORMAL attempts of the student
     * @return pinned versions by id
     */
    private Map<UUID, ChallengeVersionEntity> pinnedVersionsOf(List<AttemptEntity> attempts) {
        Set<UUID> versionIds = attempts.stream()
                .map(AttemptEntity::getChallengeVersionId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (versionIds.isEmpty()) {
            return Map.of();
        }
        return challengeVersionRepository.findAllById(versionIds).stream()
                .collect(Collectors.toMap(ChallengeVersionEntity::getId, Function.identity(),
                        (first, second) -> first));
    }

    /**
     * Top of the score scale of a version; 100 for a missing version or one that predates V30.
     *
     * @param version challenge version, or null
     * @return top of the score scale
     */
    private static int maxScoreOf(ChallengeVersionEntity version) {
        return version == null || version.getMaxScore() == null ? DEFAULT_MAX_SCORE : version.getMaxScore();
    }

    private ChallengeVersionEntity currentVersion(UUID challengeId) {
        return challengeVersionRepository.findCurrentVersionsOf(List.of(challengeId)).stream()
                .findFirst()
                .orElse(null);
    }

    /**
     * Explains a node without a counted attempt: a submission waiting for real correction
     * ({@code SUBMITTED}, {@code EVALUATING}, or {@code PENDING_MANUAL}) takes precedence, then a
     * graded result still hidden until the exam or challenge closes, then an open attempt being
     * solved, and otherwise every attempt closed without a result.
     *
     * @param nodeAttempts attempts of the node, of every category
     * @param score scores resolved for the NORMAL attempts of the node
     * @return state of the node
     */
    private static NodeAttemptState pendingState(List<AttemptEntity> nodeAttempts, ChallengeScore score) {
        if (nodeAttempts.stream()
                .anyMatch(attempt -> ProgressRules.PENDING_CORRECTION_STATES.contains(attempt.getStatus()))) {
            return NodeAttemptState.PENDING_CORRECTION;
        }
        if (score.hasHiddenAttempts()) {
            return NodeAttemptState.RESULTS_HIDDEN;
        }
        if (nodeAttempts.stream().anyMatch(attempt -> SOLVING_STATES.contains(attempt.getStatus()))) {
            return NodeAttemptState.IN_PROGRESS;
        }
        return NodeAttemptState.NO_RESULT;
    }

    private Instant earliestResultsVisibleAt(
            List<AttemptEntity> attempts,
            Set<UUID> hiddenAttemptIds,
            Map<UUID, ChallengeVersionEntity> pinnedVersions) {
        return attempts.stream()
                .filter(attempt -> hiddenAttemptIds.contains(attempt.getId()))
                .map(attempt -> NodeParameterRules.resultsVisibleAt(
                        attempt,
                        attempt.getChallengeVersionId() == null
                                ? null : pinnedVersions.get(attempt.getChallengeVersionId()),
                        clock))
                .filter(Objects::nonNull)
                .min(Instant::compareTo)
                .orElse(null);
    }

    /**
     * Node state loaded before the cohort ceiling is resolved.
     *
     * @param studentId student whose node is read
     * @param courseId course cohort of the node
     * @param nodeId roadmap node
     * @param challengeId challenge the node shows
     * @param rule counted-attempt rule of the challenge
     * @param attempts every attempt of the student at the challenge in the course
     * @param versionRetries retries of the current version, or null when it has none
     * @param attemptsUsed NORMAL attempts used in the course
     * @param results academic results of the NORMAL attempts
     * @param pinnedVersions versions the NORMAL attempts were graded with, by id
     * @param currentMaxScore top of the score scale of the current version
     * @param needsProspectiveCeiling whether the series has not started and needs the cohort ceiling
     * @param studentRequester whether the caller sees the answer as the student
     */
    private record NodeRead(
            UUID studentId,
            UUID courseId,
            UUID nodeId,
            UUID challengeId,
            CountedAttempt rule,
            List<AttemptEntity> attempts,
            Integer versionRetries,
            int attemptsUsed,
            List<AttemptResultEntity> results,
            Map<UUID, ChallengeVersionEntity> pinnedVersions,
            int currentMaxScore,
            boolean needsProspectiveCeiling,
            boolean studentRequester) {
    }

    /** Fields every answer about the node shares.
     * @param studentId student whose node is read
     * @param courseId course cohort of the node
     * @param nodeId roadmap node
     * @param challengeId challenge the node shows
     * @param rule counted-attempt rule of the challenge
     * @param attemptsUsed NORMAL attempts used in the course
     * @param attemptsLeft NORMAL attempts left in the course
     * @param maxScore top of the score scale of the current version
     */
    private record NodeView(UUID studentId, UUID courseId, UUID nodeId, UUID challengeId, CountedAttempt rule,
            int attemptsUsed, int attemptsLeft, int maxScore) {

        NodeCountedAttemptResponse without(NodeAttemptState state) {
            return without(state, null);
        }

        NodeCountedAttemptResponse without(NodeAttemptState state, Instant resultsVisibleAt) {
            return new NodeCountedAttemptResponse(studentId, courseId, nodeId, challengeId, state,
                    null, null, null, rule, attemptsUsed, attemptsLeft, maxScore, resultsVisibleAt);
        }

        NodeCountedAttemptResponse counted(UUID attemptId, ChallengeScore score, AcademicResultStatus verdict,
                int countedMaxScore) {
            return new NodeCountedAttemptResponse(studentId, courseId, nodeId, challengeId, NodeAttemptState.COUNTED,
                    attemptId, score.countedScore(), verdict, rule, attemptsUsed, attemptsLeft, countedMaxScore, null);
        }
    }
}
