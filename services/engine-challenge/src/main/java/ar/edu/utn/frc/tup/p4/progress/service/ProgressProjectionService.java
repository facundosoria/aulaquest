package ar.edu.utn.frc.tup.p4.progress.service;

import ar.edu.utn.frc.tup.p4.progress.persistence.ProgressScopeLock;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeProgressEntity;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeProgressStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeProgressRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Collection;
import java.util.Comparator;
import java.util.Map;
import java.util.HashMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Recalculates and persists the course-scoped progress projection. */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class ProgressProjectionService {
    /** Challenge identities used by closure-triggered projection updates. */
    private final ChallengeRepository challengeRepository;
    /** Attempt counts and status history. */
    private final AttemptRepository attemptRepository;
    /** Academic results used to derive progress status. */
    private final AttemptResultRepository attemptResultRepository;
    /** Course-scoped projection persistence. */
    private final ChallengeProgressRepository challengeProgressRepository;
    /** Serializes the writers of one projection. */
    private final ProgressScopeLock scopeLock;

    /**
     * Refreshes one projection after a closure, using the allowance frozen by the series.
     * The history is read under the projection scope lock, so concurrent writers cannot leave a
     * stale projection. This path never calls Courses; a later public read refreshes a series
     * without NORMAL attempts with the current cohort value.
     *
     * @param studentId student whose projection is updated
     * @param challenge challenge represented by the projection
     * @param courseId course context
     * @param updatedBy actor that causes the projection refresh
     * @return the stored projection
     */
    @Transactional
    public ChallengeProgressEntity refresh(
            UUID studentId,
            ChallengeEntity challenge,
            UUID courseId,
            UUID updatedBy) {
        UUID challengeId = challenge.getId();
        // Closure projections need the captured allowance even when failed provisioning is
        // hidden from public history and has not established a budget-consuming series.
        scopeLock.lock(studentId, challengeId, courseId);
        AttemptHistory history = history(attemptRepository
                .findByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdOrderByAttemptNumberAsc(
                        challenge.getOrganizationId(), studentId, challengeId, courseId));
        return refresh(studentId, challenge, courseId, updatedBy, history,
                ProgressRules.closureSeriesRetries(history.attempts()));
    }

    /**
     * Takes the projection scope lock and then loads the attempt history, for callers that
     * reuse the history and pass it to {@link #refresh(UUID, UUID, UUID, UUID,
     * AttemptHistory, Integer)}. Must run in the caller's write transaction.
     *
     * @param organizationId organization owning the records
     * @param studentId student identifier
     * @param challengeId challenge identifier
     * @param courseId course context
     * @return the attempt history, read after the lock
     */
    @Transactional
    public AttemptHistory lockedHistory(UUID organizationId, UUID studentId, UUID challengeId, UUID courseId) {
        scopeLock.lock(studentId, challengeId, courseId);
        return history(organizationId, studentId, challengeId, courseId);
    }

    /**
     * Refreshes one projection from an attempt history the caller already loaded with
     * {@link #lockedHistory(UUID, UUID, UUID, UUID)}, so the progress page can reuse the same rows for
     * its scores. The projection is written only when its status or attempt counts change; an
     * unchanged projection is returned as is.
     *
     * <p>The caller resolves the series allowance: the first NORMAL attempt froze it for public
     * reads, and the closure path reuses the persisted value. This service only persists the
     * projection, so it never calls Courses.
     *
     * @param studentId student whose projection is updated
     * @param challenge challenge represented by the projection; its organization owns the row
     * @param courseId course context
     * @param updatedBy actor that causes the projection refresh
     * @param history the student's attempts at this challenge in this course
     * @param seriesRetries additional attempts allowed by the series, or null without a version
     * @return the stored projection
     */
    @Transactional
    public ChallengeProgressEntity refresh(
            UUID studentId,
            ChallengeEntity challenge,
            UUID courseId,
            UUID updatedBy,
            AttemptHistory history,
            Integer seriesRetries) {
        Optional<ChallengeProgressEntity> stored = challengeProgressRepository
                .findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(
                        challenge.getOrganizationId(), studentId, challenge.getId(), courseId);
        return refresh(studentId, challenge, courseId, updatedBy, history, seriesRetries, stored);
    }

    /** Refreshes a projection using a row loaded after the caller acquired its scope lock.
     * @param studentId student identity
     * @param challenge challenge represented by the projection
     * @param courseId cohort identity
     * @param updatedBy updating actor
     * @param history history read under the scope lock
     * @param seriesRetries additional attempts allowed
     * @param stored existing projection, or empty for a new row
     * @return stored projection
     */
    @Transactional
    public ChallengeProgressEntity refresh(
            UUID studentId, ChallengeEntity challenge, UUID courseId, UUID updatedBy,
            AttemptHistory history, Integer seriesRetries, Optional<ChallengeProgressEntity> stored) {
        List<AttemptEntity> normalAttempts = history.normalAttempts();
        int attemptsUsed = normalAttempts.size();
        int attemptsLeft = ProgressRules.attemptsLeft(seriesRetries, attemptsUsed);
        ChallengeProgressStatus status = ProgressRules.status(
                attemptsUsed, attemptsLeft, history.attempts(), history.gradeResults());
        Calculated calculated = new Calculated(status, attemptsUsed, attemptsLeft);

        UUID challengeId = challenge.getId();
        if (stored.isPresent() && calculated.matches(stored.get())) {
            return stored.get();
        }
        LocalDateTime now = LocalDateTime.now();
        ChallengeProgressEntity projection = stored.orElseGet(() -> ChallengeProgressEntity.builder()
                .id(UUID.randomUUID())
                .organizationId(challenge.getOrganizationId())
                .studentId(studentId)
                .challengeId(challengeId)
                .courseId(courseId)
                .createdBy(updatedBy != null ? updatedBy : studentId)
                .createdAt(now)
                .build());
        projection.setStatus(status);
        projection.setAttemptsUsed(attemptsUsed);
        projection.setAttemptsLeft(attemptsLeft);
        projection.setUpdatedAt(now);
        return challengeProgressRepository.save(projection);
    }

    /**
     * Loads the attempts of one student at one challenge in one course, ordered by number,
     * together with the results of the normal ones.
     *
     * @param organizationId organization owning the attempts
     * @param studentId student identifier
     * @param challengeId challenge identifier
     * @param courseId course context
     * @return the attempt history
     */
    @Transactional(readOnly = true)
    public AttemptHistory history(UUID organizationId, UUID studentId, UUID challengeId, UUID courseId) {
        List<AttemptEntity> attempts = attemptRepository
                .findByOrganizationIdAndStudentIdAndChallengeIdAndCourseCohortIdOrderByAttemptNumberAsc(
                        organizationId, studentId, challengeId, courseId);
        return history(attempts);
    }

    /** Loads existing projections after all page scope locks have been acquired.
     * @param organizationId owning organization
     * @param studentId student identity
     * @param challengeIds page challenge identities
     * @param courseId cohort identity
     * @return existing projections keyed by challenge
     */
    @Transactional(readOnly = true)
    public Map<UUID, ChallengeProgressEntity> storedProjections(
            UUID organizationId, UUID studentId, Collection<UUID> challengeIds, UUID courseId) {
        if (challengeIds.isEmpty()) {
            return Map.of();
        }
        return challengeProgressRepository.findByOrganizationIdAndStudentIdAndCourseIdAndChallengeIdIn(
                organizationId, studentId, courseId, challengeIds).stream()
                .collect(Collectors.toMap(ChallengeProgressEntity::getChallengeId, Function.identity()));
    }

    /** Loads every history of a page with one attempt read and one result read.
     * @param organizationId owning organization
     * @param studentId student
     * @param challengeIds page identities
     * @param courseId cohort
     * @return complete histories including empty challenges
     */
    @Transactional(readOnly = true)
    public Map<UUID, AttemptHistory> histories(
            UUID organizationId, UUID studentId, Collection<UUID> challengeIds, UUID courseId) {
        if (challengeIds.isEmpty()) {
            return Map.of();
        }
        List<AttemptEntity> attempts = attemptRepository
                .findByOrganizationIdAndStudentIdAndCourseIdAndChallengeIdInAndDeletedAtIsNull(
                        organizationId, studentId, courseId, challengeIds).stream()
                .filter(attempt -> !Boolean.FALSE.equals(attempt.getCountsTowardBudget())
                        || attempt.getStatus() != AttemptStatus.FAILED)
                .sorted(Comparator.comparing(AttemptEntity::getAttemptNumber,
                        Comparator.nullsLast(Comparator.naturalOrder())).thenComparing(AttemptEntity::getId))
                .toList();
        List<UUID> ids = attempts.stream().filter(ProgressRules::countsAsAttemptUsed).map(AttemptEntity::getId).toList();
        Map<UUID, AttemptResultEntity> results = ids.isEmpty() ? Map.of()
                : attemptResultRepository.findByAttemptIdIn(ids).stream().collect(Collectors.toMap(
                        AttemptResultEntity::getAttemptId, Function.identity()));
        Map<UUID, List<AttemptEntity>> grouped = attempts.stream().collect(Collectors.groupingBy(AttemptEntity::getChallengeId));
        Map<UUID, AttemptHistory> histories = new HashMap<>();
        challengeIds.forEach(challengeId -> {
            List<AttemptEntity> rows = grouped.getOrDefault(challengeId, List.of());
            histories.put(challengeId, new AttemptHistory(rows, rows.stream()
                    .filter(ProgressRules::countsAsAttemptUsed).map(attempt -> results.get(attempt.getId()))
                    .filter(Objects::nonNull).toList()));
        });
        return histories;
    }

    /** Rechecks a whole page after taking its projection locks in deterministic order.
     * @param organizationId owning organization
     * @param studentId student
     * @param challengeIds page identities
     * @param courseId cohort
     * @return histories read under the locks
     */
    @Transactional
    public Map<UUID, AttemptHistory> lockedHistories(
            UUID organizationId, UUID studentId, Collection<UUID> challengeIds, UUID courseId) {
        challengeIds.stream().sorted().forEach(challengeId -> scopeLock.lock(studentId, challengeId, courseId));
        return histories(organizationId, studentId, challengeIds, courseId);
    }

    private AttemptHistory history(List<AttemptEntity> attempts) {
        List<UUID> gradeAttemptIds = attempts.stream()
                .filter(ProgressRules::countsAsAttemptUsed)
                .map(AttemptEntity::getId)
                .toList();
        List<AttemptResultEntity> gradeResults = gradeAttemptIds.isEmpty()
                ? List.of()
                : attemptResultRepository.findByAttemptIdIn(gradeAttemptIds);
        return new AttemptHistory(attempts, gradeResults);
    }

    /** Course progress before and after replacing one current academic result.
     * @param previousStatus current progress
     * @param proposedStatus progress after replacing the result
     * @param attemptsUsed normal attempts consumed
     * @param attemptsLeft remaining normal attempts
     */
    public record ProgressPreview(ChallengeProgressStatus previousStatus,
                                  ChallengeProgressStatus proposedStatus, int attemptsUsed, int attemptsLeft) {
    }

    /** Computes a proposed projection without writing it.
     * @param organizationId organization owning the attempt history
     * @param studentId student whose progress is read
     * @param challengeId challenge being revised
     * @param courseId course context
     * @param attemptId attempt whose result changes
     * @param proposedScore replacement effective score
     * @param proposedVerdict replacement verdict
     * @return current and proposed progress statuses and attempt counts, using the allowance frozen by the series
     */
    @Transactional(readOnly = true)
    public ProgressPreview previewResultChange(UUID organizationId, UUID studentId, UUID challengeId, UUID courseId,
                                               UUID attemptId, BigDecimal proposedScore,
                                               AcademicResultStatus proposedVerdict) {
        AttemptHistory current = history(organizationId, studentId, challengeId, courseId);
        AttemptEntity target = current.attempts().stream()
                .filter(attempt -> attempt.getId().equals(attemptId))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Attempt is missing from course progress history"));
        int used = current.normalAttempts().size();
        int left = ProgressRules.attemptsLeft(ProgressRules.closureSeriesRetries(current.attempts()), used);
        ChallengeProgressStatus before = ProgressRules.status(used, left,
                current.attempts(), current.gradeResults());
        if (!ProgressRules.countsForGrade(target)) {
            return new ProgressPreview(before, before, used, left);
        }
        if (current.gradeResults().stream().noneMatch(result -> result.getAttemptId().equals(attemptId))) {
            throw new IllegalStateException("Current academic result is missing from course progress history");
        }
        List<AttemptResultEntity> proposedResults = current.gradeResults().stream()
                .map(result -> result.getAttemptId().equals(attemptId)
                        ? AttemptResultEntity.builder().attemptId(attemptId).score(proposedScore)
                        .status(proposedVerdict).build() : result)
                .toList();
        ChallengeProgressStatus after = ProgressRules.status(used, left, current.attempts(), proposedResults);
        return new ProgressPreview(before, after, used, left);
    }

    /**
     * Recalculates a projection after a completed or exceptional attempt.
     *
     * @param studentId student whose projection is updated
     * @param challengeId challenge that was closed
     * @param courseId course context
     * @param updatedBy actor that causes the projection refresh
     */
    @Transactional
    public void updateOnAttemptClosed(UUID studentId, UUID challengeId, UUID courseId, UUID updatedBy) {
        ChallengeEntity challenge = challengeRepository.findById(challengeId).orElse(null);
        if (challenge == null) {
            return;
        }
        refresh(studentId, challenge, courseId, updatedBy);
    }

    /**
     * Attempts of one student at one challenge in one course, ordered by number.
     *
     * @param attempts every attempt, whatever its category
     * @param gradeResults results of the grade-counting attempts only (NORMAL and LLM)
     */
    public record AttemptHistory(List<AttemptEntity> attempts, List<AttemptResultEntity> gradeResults) {

        /**
         * Normal attempts that consume the retry budget: pending asynchronous attempts marked
         * as not counting yet and legacy rows are distinguished by {@link ProgressRules#countsTowardBudget}.
         *
         * @return budget-consuming attempts in their original order
         */
        public List<AttemptEntity> normalAttempts() {
            return attempts.stream().filter(ProgressRules::countsTowardBudget).toList();
        }

        /**
         * Activated NORMAL and LLM attempts, which feed the grade, in their original order.
         *
         * @return grade-counting attempts
         */
        public List<AttemptEntity> gradeAttempts() {
            return attempts.stream().filter(ProgressRules::countsAsAttemptUsed).toList();
        }
    }

    private record Calculated(ChallengeProgressStatus status, int attemptsUsed, int attemptsLeft) {

        boolean matches(ChallengeProgressEntity projection) {
            return status == projection.getStatus()
                    && Objects.equals(attemptsUsed, projection.getAttemptsUsed())
                    && Objects.equals(attemptsLeft, projection.getAttemptsLeft());
        }
    }
}
