package ar.edu.utn.frc.tup.p4.progress.service;

import java.util.function.Function;
import ar.edu.utn.frc.tup.p4.progress.model.CountedAttemptRule;
import ar.edu.utn.frc.tup.p4.progress.model.ChallengeGrade;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeProgressStatus;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Pure progress status, retry-budget, score, and preliminary-result rules (G09-HU10, G09-HU40, G09-HU41). */
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
final class ProgressRules {
    /** Intento inicial disponible antes de considerar los reintentos adicionales. */
    private static final int INITIAL_ATTEMPTS = 1;
    /**
     * Attempt states that wait for a correction or a manual grade.
     *
     * <p>They are the states Cursos counts as open before archiving a cohort and the ones the
     * professor's pending queue lists. {@code EVALUATING} is kept in the set because the lifecycle
     * declares it, although no engine path persists it today.
     */
    static final Set<AttemptStatus> PENDING_CORRECTION_STATES = Set.of(
            AttemptStatus.SUBMITTED, AttemptStatus.EVALUATING, AttemptStatus.PENDING_MANUAL);

    private ProgressRules() {
    }

    /**
     * Resolves the additional attempts allowed by the NORMAL series for a public view.
     *
     * <p>Every NORMAL attempt persists the allowance its opening resolved, so the series answers
     * with the one the latest opening persisted: a node override changed by the professor mid
     * series is already reflected here. A series without one shows the prospective
     * {@code min(version retries, cohort ceiling)}: RECOVERY and LLM attempts never start the
     * series. Callers resolve the cohort ceiling outside the persistence transaction and pass it
     * here only when the series has not started.
     *
     * @param attempts every attempt of the series, whatever its category
     * @param versionRetries retries configured on the current version, or null without a version
     * @param cohortRetryCeiling cohort ceiling, used only when no NORMAL attempt exists
     * @return additional attempts allowed by the series, or null without a version
     */
    static Integer seriesRetries(
            List<AttemptEntity> attempts,
            Integer versionRetries,
            Integer cohortRetryCeiling) {
        AttemptEntity latestNormal = latestNormalAttempt(attempts);
        if (latestNormal != null) {
            return latestNormal.requireEffectiveRetries();
        }
        if (versionRetries == null) {
            return null;
        }
        if (cohortRetryCeiling == null) {
            throw new IllegalStateException(
                    "A cohort retry ceiling is required for a series without a NORMAL attempt");
        }
        return Math.min(versionRetries, cohortRetryCeiling);
    }

    /**
     * Resolves the additional attempts allowed for a closure projection without calling Courses.
     *
     * <p>A started NORMAL series uses the allowance its latest opening persisted; a series with
     * only RECOVERY or LLM attempts uses the newest persisted allowance. A missing one is
     * unsupported old data.
     *
     * @param attempts every attempt of the series, whatever its category
     * @return additional attempts allowed by the series
     */
    static Integer closureSeriesRetries(List<AttemptEntity> attempts) {
        AttemptEntity latestNormal = latestNormalAttempt(attempts);
        if (latestNormal != null) {
            return latestNormal.requireEffectiveRetries();
        }
        return attempts.stream()
                .max(Comparator.comparing(AttemptEntity::getCreatedAt,
                                Comparator.nullsFirst(Comparator.naturalOrder()))
                        .thenComparing(AttemptEntity::getId))
                .map(AttemptEntity::requireEffectiveRetries)
                .orElseThrow(() -> new IllegalStateException(
                        "Attempt series has no frozen retry allowance; legacy rows are not supported"));
    }

    /**
     * Tells whether the NORMAL series has started, which means its allowance is already persisted.
     *
     * @param attempts every attempt of the series, whatever its category
     * @return true when a numbered NORMAL attempt exists
     */
    static boolean hasStartedSeries(List<AttemptEntity> attempts) {
        return latestNormalAttempt(attempts) != null;
    }

    /**
     * Latest numbered NORMAL attempt of the series, whose opening persisted the allowance the
     * series answers with.
     *
     * @param attempts every attempt of the series, whatever its category
     * @return the latest budget-consuming attempt, or null when the series has not started
     */
    private static AttemptEntity latestNormalAttempt(List<AttemptEntity> attempts) {
        return attempts.stream()
                .filter(ProgressRules::countsTowardBudget)
                .filter(attempt -> attempt.getAttemptNumber() != null)
                .max(Comparator.comparing(AttemptEntity::getAttemptNumber))
                .orElse(null);
    }

    /**
     * Calcula los intentos restantes permitidos para el alumno.
     *
     * @param retries reintentos adicionales configurados, o {@code null}
     * @param attemptsUsed cantidad de intentos normales consumidos
     * @return cantidad de intentos restantes (nunca negativo)
     */
    static int attemptsLeft(Integer retries, int attemptsUsed) {
        int allowedRetries = retries == null ? 0 : retries;
        return Math.max(0, INITIAL_ATTEMPTS + allowedRetries - attemptsUsed);
    }

    /**
     * Determines the challenge progress status based on attempts and academic results.
     *
     * <p>The {@link ChallengeProgressStatus#COMPLETED} status is irreversible: once a student
     * has achieved a passing academic result ({@link AcademicResultStatus#PASSED}) in any
     * grade-counting attempt (NORMAL or LLM, never RECOVERY), the challenge remains completed even if subsequent attempts under strategies
     * like {@code LAST} yield lower or failing grades (G09-HU10, G09-HU41). Only results of
     * attempts closed with a verdict are considered; preliminary results kept while a manual or
     * deferred evaluation is pending, and results left behind by an aborted closure, never
     * complete the challenge.
     *
     * @param attemptsUsed number of retry-consuming attempts (NORMAL only)
     * @param attemptsLeft number of available attempts left
     * @param attempts student's attempt list
     * @param normalResults results of the grade-counting attempts (NORMAL and LLM)
     * @return resulting challenge progress status
     */
    static ChallengeProgressStatus status(
            int attemptsUsed,
            int attemptsLeft,
            List<AttemptEntity> attempts,
            List<AttemptResultEntity> normalResults) {
        if (attemptsUsed == 0 && attempts.stream().noneMatch(ProgressRules::countsAsAttemptUsed)
                && !hasPendingGradeAttempt(attempts)) {
            return ChallengeProgressStatus.NOT_STARTED;
        }

        if (hasPendingGradeAttempt(attempts)) {
            return ChallengeProgressStatus.IN_PROGRESS;
        }

        boolean hasPassed = definitiveResults(attempts, normalResults).stream()
                .anyMatch(result -> AcademicResultStatus.PASSED == result.getStatus());
        if (hasPassed) {
            return ChallengeProgressStatus.COMPLETED;
        }

        if (attemptsLeft == 0) {
            return ChallengeProgressStatus.FAILED;
        }
        return ChallengeProgressStatus.IN_PROGRESS;
    }

    /**
     * Obtains the highest score among the provided results.
     *
     * @param normalResults list of results from normal attempts
     * @return highest score found, or {@code null} if no graded results exist
     */
    static BigDecimal bestScore(List<AttemptResultEntity> normalResults) {
        return normalResults.stream()
                .map(AttemptResultEntity::getScore)
                .filter(Objects::nonNull)
                .max(BigDecimal::compareTo)
                .orElse(null);
    }

    /**
     * Selects the normal attempt that counts using its raw score (G09-HU41).
     * Preliminary results of open or manually pending attempts, and results of aborted attempts,
     * are excluded so they cannot define the challenge outcome.
     *
     * @param attempts list of attempts
     * @param resultsByAttemptId map of academic results indexed by attempt id
     * @param rule configured counted attempt rule (BEST, LAST, FIRST_PASSED)
     * @return the attempt that counts, or {@code null} if none match the criteria
     */
    static AttemptEntity countedAttempt(
            List<AttemptEntity> attempts,
            Map<UUID, AttemptResultEntity> resultsByAttemptId,
            CountedAttemptRule rule) {
        return countedAttempt(attempts, resultsByAttemptId, rule, attempt -> ChallengeGrade.DEFAULT_MAX_SCORE);
    }

    /** Selects BEST by the raw percentage on each pinned academic scale.
     * @param attempts displayed attempts
     * @param resultsByAttemptId academic results
     * @param rule counted rule
     * @param maximumResolver pinned maximum score
     * @return selected attempt
     */
    static AttemptEntity countedAttempt(
            List<AttemptEntity> attempts, Map<UUID, AttemptResultEntity> resultsByAttemptId,
            CountedAttemptRule rule, Function<AttemptEntity, Integer> maximumResolver) {
        if (attempts == null || attempts.isEmpty()) {
            return null;
        }
        CountedAttemptRule resolvedRule = rule != null ? rule : CountedAttemptRule.BEST;
        Map<UUID, AttemptResultEntity> results = resultsByAttemptId != null ? resultsByAttemptId : Map.of();

        List<AttemptEntity> normalAttempts = inGradeOrder(attempts.stream()
                .filter(ProgressRules::countsForGrade)
                .filter(ProgressRules::isDefinitive)
                .toList());

        if (normalAttempts.isEmpty()) {
            return null;
        }

        return switch (resolvedRule) {
            case BEST -> selectBest(normalAttempts, results, maximumResolver);
            case LAST -> selectLast(normalAttempts, results);
            case FIRST_PASSED -> selectFirstPassed(normalAttempts, results);
        };
    }

    static ChallengeProgressStatus disclosedStatus(ChallengeProgressStatus status, boolean hiddenResults) {
        if (hiddenResults && (status == ChallengeProgressStatus.COMPLETED || status == ChallengeProgressStatus.FAILED)) {
            return ChallengeProgressStatus.IN_PROGRESS;
        }
        return status;
    }

    static boolean isNormal(AttemptEntity attempt) {
        return attempt.getCategory() == null || ChallengeCategory.NORMAL == attempt.getCategory();
    }

    /**
     * Tells whether an attempt feeds the grade: its counted attempt, its approval and its XP.
     * NORMAL and LLM attempts do; RECOVERY attempts never do. Whether an attempt spends the
     * retry budget or a life is decided by other rules and is not affected by this one.
     * Activation ({@code countsTowardBudget}) is ignored on purpose: an attempt that was never
     * activated never closes with a verdict, and {@link #isDefinitive} is what the grade reads.
     *
     * @param attempt attempt under evaluation
     * @return whether the attempt can define the grade of the challenge
     */
    static boolean countsForGrade(AttemptEntity attempt) {
        return attempt.getCategory() == null
                || attempt.getCategory() == ChallengeCategory.NORMAL
                || attempt.getCategory() == ChallengeCategory.LLM;
    }

    /**
     * Tells whether an activated NORMAL or LLM attempt is one the student used, whose result feeds the grade.
     * LLM attempts do not spend the NORMAL retry allowance ({@link #countsTowardBudget}), but they still count for the grade.
     *
     * @param attempt attempt under evaluation
     * @return whether the attempt should appear in the used-attempt count
     */
    static boolean countsAsAttemptUsed(AttemptEntity attempt) {
        boolean countedCategory = isNormal(attempt) || attempt.getCategory() == ChallengeCategory.LLM;
        return countedCategory && !Boolean.FALSE.equals(attempt.getCountsTowardBudget());
    }

    /**
     * Tells whether a normal attempt consumes the challenge retry budget.
     *
     * <p>Only an attempt explicitly marked {@code countsTowardBudget == false} does not
     * consume the budget: it was never activated, and that state persists when provisioning
     * fails. Rows written before the flag existed carry {@code null} and keep counting, so
     * historical behavior is unchanged.
     *
     * @param attempt attempt under evaluation
     * @return {@code true} when the attempt counts toward the retry budget
     */
    public static boolean countsTowardBudget(AttemptEntity attempt) {
        return isNormal(attempt) && !Boolean.FALSE.equals(attempt.getCountsTowardBudget());
    }

    /**
     * Tells whether an attempt closed with the verdict that makes its result definitive.
     *
     * <p>Preliminary results stored while a manual or deferred evaluation is still pending and
     * results left behind by an aborted closure ({@link AttemptStatus#FAILED}: expiration,
     * cancellation, or abandonment) are audit records only, so they never define the challenge
     * outcome. Only a persisted {@link AttemptStatus#COMPLETED} status makes a result definitive.
     *
     * @param attempt attempt holding the result
     * @return {@code true} when the attempt closed with a verdict
     */
    static boolean isDefinitive(AttemptEntity attempt) {
        return attempt.getStatus() == AttemptStatus.COMPLETED;
    }

    /**
     * Keeps only the results of grade-counting attempts closed with a verdict.
     *
     * @param attempts attempts whose results are being filtered
     * @param results results to filter
     * @return results of definitive grade-counting attempts, in their original order
     */
    static List<AttemptResultEntity> definitiveResults(
            List<AttemptEntity> attempts, List<AttemptResultEntity> results) {
        Set<UUID> definitiveAttemptIds = attempts.stream()
                .filter(ProgressRules::countsForGrade)
                .filter(ProgressRules::isDefinitive)
                .map(AttemptEntity::getId)
                .collect(Collectors.toSet());
        return results.stream()
                .filter(result -> definitiveAttemptIds.contains(result.getAttemptId()))
                .toList();
    }

    static boolean hasPendingGradeAttempt(List<AttemptEntity> attempts) {
        return attempts.stream()
                .filter(ProgressRules::countsForGrade)
                .anyMatch(attempt -> isPending(attempt.getStatus()));
    }

    /**
     * Obtains the resolution time of an attempt in whole minutes.
     *
     * <p>Practical attempts measure the server-side resolution time frozen at submission; every
     * other attempt falls back to the elapsed time between opening and closure, which is all the
     * historical rows carry. Both the student history and the professor review share this rule.
     *
     * @param attempt attempt being described
     * @param practicalChallenge whether the attempt belongs to a practical challenge
     * @return elapsed minutes, or {@code null} when the attempt has no usable timestamps
     */
    static Long durationMinutes(AttemptEntity attempt, boolean practicalChallenge) {
        if (practicalChallenge && attempt.getResolutionDurationSeconds() != null) {
            return Duration.ofSeconds(attempt.getResolutionDurationSeconds()).toMinutes();
        }
        if (attempt.getStartedAt() != null && attempt.getCompletedAt() != null) {
            return Duration.between(attempt.getStartedAt(), attempt.getCompletedAt()).toMinutes();
        }
        return null;
    }

    /**
     * Orders the grade-counting attempts from the first to the last one of the series.
     * Numbered attempts always keep their attempt number order. LLM attempts carry no number,
     * so each one is placed by when it really ended (completion, else submission, else start,
     * else creation) before the first numbered attempt that ended after it. Equal moments place
     * the numbered attempt first, and unnumbered ones are tied by id so the order stays
     * deterministic.
     *
     * @param attempts definitive attempts that count for the grade
     * @return the same attempts, first to last
     */
    private static List<AttemptEntity> inGradeOrder(List<AttemptEntity> attempts) {
        Comparator<UUID> byId = Comparator.nullsLast(Comparator.<UUID>naturalOrder());
        Comparator<LocalDateTime> byTime = Comparator.nullsLast(Comparator.<LocalDateTime>naturalOrder());
        List<AttemptEntity> numbered = attempts.stream()
                .filter(attempt -> attempt.getAttemptNumber() != null)
                .sorted(Comparator.comparing(AttemptEntity::getAttemptNumber)
                        .thenComparing(AttemptEntity::getId, byId))
                .toList();
        List<AttemptEntity> unnumbered = attempts.stream()
                .filter(attempt -> attempt.getAttemptNumber() == null)
                .sorted(Comparator.comparing(ProgressRules::endedAt, byTime)
                        .thenComparing(AttemptEntity::getId, byId))
                .toList();
        // The numbered series never changes its own order: each unnumbered attempt is placed
        // before the first numbered one that ended after it, so a late manual grade of an older
        // attempt cannot move it past a newer one.
        List<AttemptEntity> ordered = new ArrayList<>(attempts.size());
        int next = 0;
        for (AttemptEntity attempt : numbered) {
            while (next < unnumbered.size()
                    && byTime.compare(endedAt(unnumbered.get(next)), endedAt(attempt)) < 0) {
                ordered.add(unnumbered.get(next));
                next++;
            }
            ordered.add(attempt);
        }
        ordered.addAll(unnumbered.subList(next, unnumbered.size()));
        return List.copyOf(ordered);
    }

    private static LocalDateTime endedAt(AttemptEntity attempt) {
        if (attempt.getCompletedAt() != null) {
            return attempt.getCompletedAt();
        }
        if (attempt.getSubmittedAt() != null) {
            return attempt.getSubmittedAt();
        }
        return attempt.getStartedAt() != null ? attempt.getStartedAt() : attempt.getCreatedAt();
    }

    private static AttemptEntity selectBest(
            List<AttemptEntity> normalAttempts,
            Map<UUID, AttemptResultEntity> results, Function<AttemptEntity, Integer> maximumResolver) {
        AttemptEntity bestAttempt = null;
        BigDecimal bestAttemptScore = null;
        BigDecimal bestMaximum = BigDecimal.ONE;

        for (AttemptEntity attempt : normalAttempts) {
            AttemptResultEntity result = results.get(attempt.getId());
            BigDecimal score = result == null ? null : result.getScore();
            if (score == null) {
                // Only a scored attempt needs its pinned scale.
                continue;
            }
            Integer pinnedMaximum = maximumResolver.apply(attempt);
            BigDecimal maximum = BigDecimal.valueOf(pinnedMaximum == null ? ChallengeGrade.DEFAULT_MAX_SCORE : pinnedMaximum);
            if (maximum.signum() <= 0) {
                throw new IllegalStateException("A pinned score scale must be positive");
            }
            if (bestAttemptScore == null
                    || score.multiply(bestMaximum).compareTo(bestAttemptScore.multiply(maximum)) > 0) {
                bestAttemptScore = score;
                bestMaximum = maximum;
                bestAttempt = attempt;
            }
        }
        return bestAttempt;
    }

    private static AttemptEntity selectLast(
            List<AttemptEntity> normalAttempts,
            Map<UUID, AttemptResultEntity> results) {
        for (int i = normalAttempts.size() - 1; i >= 0; i--) {
            AttemptEntity candidate = normalAttempts.get(i);
            AttemptResultEntity result = results.get(candidate.getId());
            if (result != null && result.getScore() != null) {
                return candidate;
            }
            if (candidate.getStatus() == AttemptStatus.COMPLETED) {
                return candidate;
            }
        }
        return null;
    }

    private static AttemptEntity selectFirstPassed(
            List<AttemptEntity> normalAttempts,
            Map<UUID, AttemptResultEntity> results) {
        for (AttemptEntity attempt : normalAttempts) {
            AttemptResultEntity result = results.get(attempt.getId());
            if (result != null && AcademicResultStatus.PASSED == result.getStatus()) {
                return attempt;
            }
        }
        return null;
    }

    private static boolean isPending(AttemptStatus status) {
        return status == AttemptStatus.PROVISIONING || status == AttemptStatus.STARTED
                || status == AttemptStatus.SUBMITTED || status == AttemptStatus.EVALUATING
                || status == AttemptStatus.PENDING_MANUAL;
    }
}
