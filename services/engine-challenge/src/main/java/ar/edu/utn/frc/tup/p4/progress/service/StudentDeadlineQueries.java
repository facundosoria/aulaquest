package ar.edu.utn.frc.tup.p4.progress.service;

import ar.edu.utn.frc.tup.p4.shared.api.progress.StudentDeadlineItemResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.StudentDeadlinesResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeProgressStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import java.time.Clock;
import java.time.Instant;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParametersProvider;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Assembles challenge deadlines and progress for the student's schedule timeline.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class StudentDeadlineQueries {

    /** Attempt ordering: numbered attempts precede non-numbered, chronological tie-breaking. */
    private static final Comparator<AttemptEntity> ATTEMPT_ORDER = Comparator.comparing(
            AttemptEntity::getAttemptNumber, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(AttemptEntity::getStartedAt, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(AttemptEntity::getId);

    /** Challenge repository. */
    private final ChallengeRepository challengeRepository;

    /** Challenge version repository. */
    private final ChallengeVersionRepository challengeVersionRepository;

    /** Attempt repository. */
    private final AttemptRepository attemptRepository;

    /** Attempt result repository. */
    private final AttemptResultRepository attemptResultRepository;

    /** Manages visibility of preliminary results. */
    private final ProgressResultVisibility resultVisibility;

    /** Access policy for role precedence and course enrollment checks. */
    private final ProgressAccessPolicy accessPolicy;

    /** Clock for zoneless deadlines and response timestamps. */
    private final Clock clock;

    /** Prospective cohort allowance, resolved outside persistence transactions. */
    private final CourseParametersProvider courseParameters;

    /**
     * Resolves deadlines and student progress for the requested challenges, validating course access.
     *
     * @param studentId authenticated student identifier
     * @param roles authenticated roles
     * @param organizationId requester organization
     * @param challengeIds candidate challenge identifiers
     * @param courseId optional course cohort identifier
     * @return deadlines response containing only challenges with deadlines
     */
    public StudentDeadlinesResponse getOwnDeadlines(
            UUID studentId,
            Collection<String> roles,
            UUID organizationId,
            Collection<UUID> challengeIds,
            UUID courseId) {
        if (courseId != null) {
            accessPolicy.resolveStudent(studentId, roles, organizationId, courseId, null);
        }
        return resolveDeadlines(studentId, organizationId, challengeIds, courseId);
    }

    /**
     * Resolves deadlines and student progress defaulting to student role.
     *
     * @param studentId authenticated student identifier
     * @param organizationId requester organization
     * @param challengeIds candidate challenge identifiers
     * @param courseId optional course cohort identifier
     * @return deadlines response containing only challenges with deadlines
     */
    public StudentDeadlinesResponse getOwnDeadlines(
            UUID studentId,
            UUID organizationId,
            Collection<UUID> challengeIds,
            UUID courseId) {
        return getOwnDeadlines(studentId, List.of("ROLE_STUDENT"), organizationId, challengeIds, courseId);
    }

    private StudentDeadlinesResponse resolveDeadlines(
            UUID studentId,
            UUID organizationId,
            Collection<UUID> challengeIds,
            UUID courseId) {
        if (challengeIds == null || challengeIds.isEmpty()) {
            return new StudentDeadlinesResponse(List.of(), Instant.now(clock));
        }

        List<UUID> distinctChallengeIds = challengeIds.stream()
                .filter(Objects::nonNull)
                .distinct()
                .toList();

        if (distinctChallengeIds.isEmpty()) {
            return new StudentDeadlinesResponse(List.of(), Instant.now(clock));
        }

        Map<UUID, ChallengeEntity> challengesById = challengeRepository.findAllById(distinctChallengeIds).stream()
                .filter(challenge -> challenge.belongsTo(organizationId))
                .collect(Collectors.toMap(ChallengeEntity::getId, Function.identity()));

        if (challengesById.isEmpty()) {
            return new StudentDeadlinesResponse(List.of(), Instant.now(clock));
        }

        List<AttemptEntity> studentAttempts = findStudentAttempts(
                organizationId, studentId, courseId, challengesById.keySet());
        Map<UUID, List<AttemptEntity>> attemptsByChallenge = studentAttempts.stream()
                .collect(Collectors.groupingBy(AttemptEntity::getChallengeId));

        Map<UUID, ChallengeVersionEntity> currentVersions = findCurrentVersions(challengesById.keySet());
        Map<UUID, ChallengeVersionEntity> pinnedVersions = findPinnedVersions(studentAttempts);
        Map<UUID, AttemptResultEntity> resultsByAttemptId = findResultsByAttemptId(studentAttempts);

        Map<UUID, Integer> ceilings = new HashMap<>();
        List<StudentDeadlineItemResponse> sortedItems = challengesById.values().stream()
                .flatMap(challenge -> deadlineItems(
                        challenge,
                        attemptsByChallenge.getOrDefault(challenge.getId(), List.of()),
                        courseId,
                        pinnedVersions,
                        currentVersions,
                        resultsByAttemptId, ceilings).stream())
                .sorted(Comparator.comparing(StudentDeadlineItemResponse::dueAt)
                        .thenComparing(item -> Objects.toString(item.title(), ""), String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(StudentDeadlineItemResponse::challengeId)
                        .thenComparing(StudentDeadlineItemResponse::courseId, Comparator.nullsFirst(Comparator.naturalOrder())))
                .toList();

        return new StudentDeadlinesResponse(sortedItems, Instant.now(clock));
    }

    private List<AttemptEntity> findStudentAttempts(
            UUID organizationId,
            UUID studentId,
            UUID courseId,
            Set<UUID> challengeIds) {
        if (courseId != null) {
            return attemptRepository.findByOrganizationIdAndStudentIdAndCourseIdAndChallengeIdInAndDeletedAtIsNull(
                    organizationId, studentId, courseId, challengeIds);
        }
        return attemptRepository.findByOrganizationIdAndStudentIdAndChallengeIdInAndDeletedAtIsNull(
                organizationId, studentId, challengeIds);
    }

    private Map<UUID, ChallengeVersionEntity> findCurrentVersions(Set<UUID> challengeIds) {
        return challengeVersionRepository.findCurrentVersionsOf(List.copyOf(challengeIds)).stream()
                .collect(Collectors.toMap(
                        ChallengeVersionEntity::getChallengeId,
                        Function.identity(),
                        (existing, candidate) -> existing));
    }

    private Map<UUID, ChallengeVersionEntity> findPinnedVersions(List<AttemptEntity> studentAttempts) {
        List<UUID> pinnedVersionIds = studentAttempts.stream()
                .map(AttemptEntity::getChallengeVersionId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();

        if (pinnedVersionIds.isEmpty()) {
            return Map.of();
        }

        return challengeVersionRepository.findAllById(pinnedVersionIds).stream()
                .collect(Collectors.toMap(
                        ChallengeVersionEntity::getId,
                        Function.identity(),
                        (existing, candidate) -> existing));
    }

    private Map<UUID, AttemptResultEntity> findResultsByAttemptId(List<AttemptEntity> studentAttempts) {
        // NORMAL and LLM attempts feed the status, so the results of both are loaded.
        List<UUID> gradeAttemptIds = studentAttempts.stream()
                .filter(ProgressRules::countsAsAttemptUsed)
                .map(AttemptEntity::getId)
                .toList();

        if (gradeAttemptIds.isEmpty()) {
            return Map.of();
        }

        return attemptResultRepository.findByAttemptIdIn(gradeAttemptIds).stream()
                .collect(Collectors.toMap(
                        AttemptResultEntity::getAttemptId,
                        Function.identity(),
                        (existing, candidate) -> existing));
    }

    private List<StudentDeadlineItemResponse> deadlineItems(
            ChallengeEntity challenge, List<AttemptEntity> attempts, UUID requestedCourseId,
            Map<UUID, ChallengeVersionEntity> pinnedVersions,
            Map<UUID, ChallengeVersionEntity> currentVersions,
            Map<UUID, AttemptResultEntity> resultsByAttemptId,
            Map<UUID, Integer> ceilings) {
        Map<UUID, List<AttemptEntity>> cohorts = new HashMap<>();
        if (requestedCourseId != null || attempts.isEmpty()) {
            cohorts.put(requestedCourseId, attempts);
        } else {
            attempts.forEach(attempt ->
                    cohorts.computeIfAbsent(attempt.getCourseId(), ignored -> new ArrayList<>()).add(attempt));
        }
        return cohorts.entrySet().stream().map(entry -> buildDeadlineItem(
                challenge, entry.getValue(), entry.getKey(), pinnedVersions, currentVersions,
                resultsByAttemptId, ceilings)).flatMap(Optional::stream).toList();
    }

    private Optional<StudentDeadlineItemResponse> buildDeadlineItem(
            ChallengeEntity challenge,
            List<AttemptEntity> attempts,
            UUID requestedCourseId,
            Map<UUID, ChallengeVersionEntity> pinnedVersions,
            Map<UUID, ChallengeVersionEntity> currentVersions,
            Map<UUID, AttemptResultEntity> resultsByAttemptId,
            Map<UUID, Integer> ceilings) {
        boolean hasHistoricalAttempts = !attempts.isEmpty();
        if (!visibleChallenge(challenge, hasHistoricalAttempts)) {
            return Optional.empty();
        }

        List<AttemptEntity> sortedAttempts = attempts.stream()
                .sorted(ATTEMPT_ORDER)
                .toList();

        ChallengeVersionEntity effectiveVersion = resolveEffectiveVersion(
                challenge.getId(), sortedAttempts, pinnedVersions, currentVersions);

        if (effectiveVersion == null || effectiveVersion.getDueDate() == null) {
            return Optional.empty();
        }

        Instant dueAt = effectiveVersion.getDueDate().atZone(clock.getZone()).toInstant();
        UUID effectiveCourseId = resolveCourseId(requestedCourseId, sortedAttempts);

        List<AttemptEntity> normalAttempts = sortedAttempts.stream()
                .filter(ProgressRules::countsTowardBudget)
                .toList();
        int attemptsUsed = normalAttempts.size();
        Integer ceiling = effectiveCourseId != null && !ProgressRules.hasStartedSeries(sortedAttempts)
                ? ceilings.computeIfAbsent(effectiveCourseId,
                        course -> courseParameters.forCourse(course, challenge.getOrganizationId()).maxRetries()) : null;
        int attemptsLeft = effectiveCourseId == null && !ProgressRules.hasStartedSeries(sortedAttempts)
                ? 0 : ProgressRules.attemptsLeft(
                        ProgressRules.seriesRetries(sortedAttempts, effectiveVersion.getRetries(), ceiling), attemptsUsed);
        ChallengeProgressStatus status = calculateStatus(
                sortedAttempts, resultsByAttemptId, attemptsUsed, attemptsLeft);

        return Optional.of(new StudentDeadlineItemResponse(
                challenge.getId(),
                effectiveCourseId,
                effectiveVersion.getTitle(),
                challenge.getType(),
                dueAt,
                status,
                attemptsLeft));
    }

    private UUID resolveCourseId(UUID requestedCourseId, List<AttemptEntity> sortedAttempts) {
        if (requestedCourseId != null) {
            return requestedCourseId;
        }
        if (sortedAttempts.isEmpty()) {
            return null;
        }
        return sortedAttempts.get(sortedAttempts.size() - 1).getCourseId();
    }

    private ChallengeProgressStatus calculateStatus(
            List<AttemptEntity> sortedAttempts,
            Map<UUID, AttemptResultEntity> resultsByAttemptId,
            int attemptsUsed,
            int attemptsLeft) {
        // The status reads every grade-counting attempt, including LLM ones that spend no retry.
        List<AttemptResultEntity> normalResults = sortedAttempts.stream()
                .filter(ProgressRules::countsAsAttemptUsed)
                .map(attempt -> resultsByAttemptId.get(attempt.getId()))
                .filter(Objects::nonNull)
                .toList();

        ChallengeProgressStatus rawStatus = ProgressRules.status(
                attemptsUsed, attemptsLeft, sortedAttempts, normalResults);

        boolean hasHiddenAttempts = !resultVisibility.hiddenAttempts(sortedAttempts, true).isEmpty();
        return ProgressRules.disclosedStatus(rawStatus, hasHiddenAttempts);
    }

    private ChallengeVersionEntity resolveEffectiveVersion(
            UUID challengeId,
            List<AttemptEntity> sortedAttempts,
            Map<UUID, ChallengeVersionEntity> pinnedVersions,
            Map<UUID, ChallengeVersionEntity> currentVersions) {
        if (!sortedAttempts.isEmpty()) {
            for (int i = sortedAttempts.size() - 1; i >= 0; i--) {
                UUID pinnedId = sortedAttempts.get(i).getChallengeVersionId();
                if (pinnedId != null && pinnedVersions.containsKey(pinnedId)) {
                    return pinnedVersions.get(pinnedId);
                }
            }
        }
        return currentVersions.get(challengeId);
    }

    private boolean visibleChallenge(ChallengeEntity challenge, boolean hasHistoricalAttempts) {
        return (ChallengeStatus.PUBLISHED == challenge.getStatus() && challenge.getArchivedAt() == null)
                || (ChallengeStatus.ARCHIVED == challenge.getStatus() && hasHistoricalAttempts);
    }
}
