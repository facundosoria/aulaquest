package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.attempts.model.ExperienceBreakdown;
import ar.edu.utn.frc.tup.p4.attempts.model.StreakCounters;
import ar.edu.utn.frc.tup.p4.attempts.model.StreakRewards;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptStreaksResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.model.StreakSettings;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseStreakSettingsProvider;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptExperienceModifierEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptStreakSnapshotEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.StudentStreakClaimEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptExperienceModifierRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptStreakSnapshotRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.StudentStreakClaimRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Evaluates, snapshots and awards daily goal, daily streak, and challenge streak rewards
 * within a course cohort.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class StreakService {

    /** Daily goal target used when a restored snapshot has none. */
    private static final int DEFAULT_DAILY_GOAL_TARGET = 3;

    /** Cohort streak settings cached by the Courses integration. */
    private final CourseStreakSettingsProvider settingsProvider;

    /** Graded attempt history lookup. */
    private final AttemptRepository attempts;

    /** Academic results lookup for attempts. */
    private final AttemptResultRepository results;

    /** Frozen streak counters snapshot persistence. */
    private final AttemptStreakSnapshotRepository snapshots;

    /** Stored student streak claims. */
    private final StudentStreakClaimRepository claims;

    /** Stored experience modifiers, used to inspect frozen boost XP amounts. */
    private final AttemptExperienceModifierRepository modifiers;

    /** Transactional advisory lock for the cohort and student scope. */
    private final StreakScopeLock scopeLock;

    /** Clock used to interpret timestamps into the storage zone. */
    private final Clock clock;

    /**
     * Evaluates, snapshots and awards daily goal and streak rewards for an attempt within
     * its closing transaction.
     *
     * @param attempt attempt being closed
     * @param verdict academic grading verdict
     * @return awarded streak rewards
     */
    @Transactional
    public StreakRewards evaluateAndClaim(AttemptEntity attempt, AcademicResultStatus verdict) {
        if (!eligible(attempt)) {
            return StreakRewards.none();
        }

        UUID courseCohortId = attempt.getCourseId();
        UUID studentId = attempt.getStudentId();
        UUID attemptId = attempt.getId();

        // Replay needs no remote read; a new calculation resolves settings before taking the lock.
        Optional<AttemptStreakSnapshotEntity> replay = snapshots.findById(attemptId);
        if (replay.isPresent()) {
            return storedRewards(replay.get(), attemptId);
        }
        StreakSettings settings = settingsProvider.settingsFor(courseCohortId, attempt.getOrganizationId());
        scopeLock.lock(courseCohortId, studentId);

        Optional<AttemptStreakSnapshotEntity> existingSnapshot = snapshots.findById(attemptId);
        if (existingSnapshot.isPresent()) {
            return storedRewards(existingSnapshot.get(), attemptId);
        }

        if (settings == null || !settings.anyEnabled()) {
            return StreakRewards.none();
        }
        return recalculate(attempt, verdict, settings, false);
    }

    /**
     * Reads the streak counters and claims frozen when the attempt was evaluated.
     *
     * @param attemptId attempt identity
     * @return stored rewards, or empty when the attempt has no snapshot
     */
    @Transactional(readOnly = true)
    public Optional<StreakRewards> storedRewardsOf(UUID attemptId) {
        if (attemptId == null) {
            return Optional.empty();
        }
        return snapshots.findById(attemptId).map(snapshot -> storedRewards(snapshot, attemptId));
    }

    /** Reads counters in one batch without fetching reward claims for each history row.
     * @param attemptIds graded history identities
     * @return stored counters by attempt identity
     */
    @Transactional(readOnly = true)
    public Map<UUID, StreakCounters> storedCountersOf(List<UUID> attemptIds) {
        if (attemptIds.isEmpty()) {
            return Map.of();
        }
        return snapshots.findAllById(attemptIds).stream().collect(Collectors.toMap(
                AttemptStreakSnapshotEntity::getAttemptId, StreakService::storedCounters));
    }

    private static StreakCounters storedCounters(AttemptStreakSnapshotEntity snap) {
        return new StreakCounters(snap.getDailyPassedCount(), snap.getDailyStreakDays(),
                snap.getChallengeStreakCount(), snap.getDailyBoostPercent(), snap.getChallengeBoostPercent());
    }

    /**
     * Simulates the streak rewards of an attempt for a replacement verdict without writing.
     *
     * <p>A passing attempt that already passed keeps its stored snapshot and claims, so a grade
     * change with the same verdict keeps the stored boost percentages. Otherwise the counters are
     * recomputed with the replacement verdict, and a daily claim is only simulated when no other
     * attempt already took it on that day.
     *
     * @param attempt attempt being rectified
     * @param proposedVerdict replacement academic verdict
     * @return simulated streak rewards
     */
    @Transactional(readOnly = true)
    public StreakRewards simulate(AttemptEntity attempt, AcademicResultStatus proposedVerdict) {
        if (!eligible(attempt)) {
            return StreakRewards.none();
        }
        Optional<AttemptStreakSnapshotEntity> existingSnapshot = snapshots.findById(attempt.getId());
        if (keepsStoredRewards(existingSnapshot, attempt.getId(), proposedVerdict)) {
            return storedRewards(existingSnapshot.orElseThrow(), attempt.getId());
        }
        StreakSettings settings = settingsProvider.settingsFor(
                attempt.getCourseId(), attempt.getOrganizationId());
        if (settings == null || !settings.anyEnabled()) {
            return StreakRewards.none();
        }
        return recalculate(attempt, proposedVerdict, settings, true);
    }

    /**
     * Recomputes and replaces the streak snapshot and claims of an attempt for a replacement
     * verdict.
     *
     * <p>The cohort and student advisory lock serializes the replacement with other closures.
     * A passing attempt that already passed keeps its stored rewards. Otherwise the attempt's
     * claims are deleted and its snapshot is replaced before the eligible claims are inserted
     * again. A daily claim is only inserted when no other attempt already took it on that day.
     *
     * @param attempt attempt being rectified
     * @param proposedVerdict replacement academic verdict
     * @return replacement streak rewards
     */
    @Transactional
    public StreakRewards recomputeAndReplace(AttemptEntity attempt, AcademicResultStatus proposedVerdict) {
        if (!eligible(attempt)) {
            return StreakRewards.none();
        }
        UUID courseCohortId = attempt.getCourseId();
        UUID studentId = attempt.getStudentId();
        UUID attemptId = attempt.getId();

        Optional<AttemptStreakSnapshotEntity> replay = snapshots.findById(attemptId);
        if (keepsStoredRewards(replay, attemptId, proposedVerdict)) {
            return storedRewards(replay.orElseThrow(), attemptId);
        }
        StreakSettings settings = settingsProvider.settingsFor(courseCohortId, attempt.getOrganizationId());
        scopeLock.lock(courseCohortId, studentId);

        Optional<AttemptStreakSnapshotEntity> existingSnapshot = snapshots.findById(attemptId);
        if (keepsStoredRewards(existingSnapshot, attemptId, proposedVerdict)) {
            return storedRewards(existingSnapshot.orElseThrow(), attemptId);
        }

        claims.deleteByAttemptId(attemptId);

        if (settings == null || !settings.anyEnabled()) {
            existingSnapshot.ifPresent(snapshot -> snapshots.upsert(zeroSnapshot(attemptId)));
            return StreakRewards.none();
        }
        return recalculate(attempt, proposedVerdict, settings, false);
    }

    /**
     * Reads the frozen streak snapshot, awarded claims, and calculated boosts for an attempt.
     *
     * @param attempt attempt to query
     * @return streaks response block, or empty when no snapshot exists
     */
    @Transactional(readOnly = true)
    public Optional<AttemptStreaksResponse> streaksOf(AttemptEntity attempt) {
        if (attempt == null || attempt.getId() == null) {
            return Optional.empty();
        }
        Optional<AttemptStreakSnapshotEntity> snapshotOpt = snapshots.findById(attempt.getId());
        if (snapshotOpt.isEmpty()) {
            return Optional.empty();
        }
        AttemptStreakSnapshotEntity snap = snapshotOpt.get();
        List<StudentStreakClaimEntity> attemptClaims = claims.findByAttemptId(attempt.getId());
        List<AttemptExperienceModifierEntity> attemptModifiers = modifiers != null
                ? modifiers.findByAttemptIdOrderByPosition(attempt.getId())
                : List.of();

        StreakSettings settings = attempt.getCourseId() != null
                ? settingsProvider.settingsFor(attempt.getCourseId(), attempt.getOrganizationId())
                : null;
        int target = (settings != null && settings.dailyGoal() != null)
                ? settings.dailyGoal().targetChallenges()
                : DEFAULT_DAILY_GOAL_TARGET;

        int dailyBoostXp = findModifierBonusXp(attemptModifiers, ExperienceBreakdown.DAILY_STREAK_BOOST);
        int challengeBoostXp = findModifierBonusXp(attemptModifiers, ExperienceBreakdown.CHALLENGE_STREAK_BOOST);

        StudentStreakClaimEntity goalClaim = findClaim(attemptClaims, StreakRewards.TYPE_DAILY_GOAL);
        StudentStreakClaimEntity dailyClaim = findClaim(attemptClaims, StreakRewards.TYPE_DAILY_STREAK);
        StudentStreakClaimEntity challengeClaim = findClaim(attemptClaims, StreakRewards.TYPE_CHALLENGE_STREAK);

        AttemptStreaksResponse.DailyGoal goal = new AttemptStreaksResponse.DailyGoal(
                snap.getDailyPassedCount(),
                target,
                goalClaim != null ? goalClaim.getBonusXp() : 0,
                goalClaim != null ? goalClaim.getBonusCoins() : 0);

        AttemptStreaksResponse.Daily daily = new AttemptStreaksResponse.Daily(
                snap.getDailyStreakDays(),
                snap.getDailyBoostPercent(),
                dailyBoostXp,
                dailyClaim != null ? dailyClaim.getBonusXp() : 0,
                dailyClaim != null ? dailyClaim.getBonusCoins() : 0);

        AttemptStreaksResponse.Challenges challenges = new AttemptStreaksResponse.Challenges(
                snap.getChallengeStreakCount(),
                snap.getChallengeBoostPercent(),
                challengeBoostXp,
                challengeClaim != null ? challengeClaim.getBonusXp() : 0,
                challengeClaim != null ? challengeClaim.getBonusCoins() : 0);

        return Optional.of(new AttemptStreaksResponse(goal, daily, challenges));
    }

    private static int findModifierBonusXp(List<AttemptExperienceModifierEntity> list, String type) {
        if (list == null) {
            return 0;
        }
        return list.stream()
                .filter(m -> Objects.equals(m.getType(), type))
                .findFirst()
                .map(AttemptExperienceModifierEntity::getBonusXp)
                .orElse(0);
    }

    private static StudentStreakClaimEntity findClaim(List<StudentStreakClaimEntity> list, String type) {
        if (list == null) {
            return null;
        }
        return list.stream()
                .filter(c -> Objects.equals(c.getType(), type))
                .findFirst()
                .orElse(null);
    }

    private StreakRewards recalculate(AttemptEntity attempt, AcademicResultStatus verdict,
            StreakSettings settings, boolean readOnly) {
        UUID courseCohortId = attempt.getCourseId();
        UUID studentId = attempt.getStudentId();
        UUID attemptId = attempt.getId();

        List<StreakCalculator.Entry> history = loadHistory(courseCohortId, studentId);
        StreakCalculator.Entry current = toCurrentEntry(attempt, verdict);
        StreakCounters counters = StreakCalculator.calculate(history, current, settings);

        if (!readOnly) {
            AttemptStreakSnapshotEntity snapshot = AttemptStreakSnapshotEntity.builder()
                    .attemptId(attemptId)
                    .dailyPassedCount(counters.dailyPassedCount())
                    .dailyStreakDays(counters.dailyStreakDays())
                    .challengeStreakCount(counters.challengeStreakCount())
                    .dailyBoostPercent(counters.dailyBoostPercent())
                    .challengeBoostPercent(counters.challengeBoostPercent())
                    .build();
            snapshots.upsert(snapshot);
        }

        List<StreakRewards.Claim> awardedClaims = new ArrayList<>();
        if (verdict == AcademicResultStatus.PASSED) {
            Instant submissionInstant = submissionInstant(attempt);
            LocalDate localDay = submissionInstant.atZone(settings.timezone()).toLocalDate();
            // An LLM attempt grants experience only (Accounting never credits its coins), so its
            // bonuses are claimed without coins; a coins-only bonus is not claimed at all.
            StreakSettings claimSettings = attempt.getCategory() == ChallengeCategory.LLM
                    ? settings.withoutBonusCoins()
                    : settings;

            evaluateDailyGoalClaim(
                    new ClaimTarget(courseCohortId, studentId, attemptId), localDay, counters, claimSettings,
                    awardedClaims, readOnly);
            evaluateDailyStreakClaim(
                    new ClaimTarget(courseCohortId, studentId, attemptId), localDay, counters, claimSettings,
                    awardedClaims, readOnly);
            evaluateChallengeStreakClaim(
                    courseCohortId, studentId, attemptId, counters, claimSettings, awardedClaims, readOnly);
        }
        return new StreakRewards(counters, awardedClaims);
    }

    private void evaluateDailyGoalClaim(
            ClaimTarget target,
            LocalDate localDay,
            StreakCounters counters,
            StreakSettings settings,
            List<StreakRewards.Claim> awardedClaims,
            boolean readOnly) {
        UUID courseCohortId = target.courseCohortId();
        UUID studentId = target.studentId();
        UUID attemptId = target.attemptId();
        StreakSettings.DailyGoal goal = settings.dailyGoal();
        if (goal.enabled()
                && counters.dailyPassedCount() >= goal.targetChallenges()
                && (goal.bonusXp() > 0 || goal.bonusCoins() > 0)
                && dailyClaimAvailable(courseCohortId, studentId, attemptId,
                        StreakRewards.TYPE_DAILY_GOAL, localDay, readOnly)) {
            StudentStreakClaimEntity claim = StudentStreakClaimEntity.builder()
                    .id(UUID.randomUUID())
                    .courseCohortId(courseCohortId)
                    .userId(studentId)
                    .attemptId(attemptId)
                    .type(StreakRewards.TYPE_DAILY_GOAL)
                    .claimDate(localDay)
                    .streakLength(counters.dailyPassedCount())
                    .bonusXp(goal.bonusXp())
                    .bonusCoins(goal.bonusCoins())
                    .build();
            storeClaim(claim, awardedClaims, readOnly);
        }
    }

    private void evaluateDailyStreakClaim(
            ClaimTarget target,
            LocalDate localDay,
            StreakCounters counters,
            StreakSettings settings,
            List<StreakRewards.Claim> awardedClaims,
            boolean readOnly) {
        UUID courseCohortId = target.courseCohortId();
        UUID studentId = target.studentId();
        UUID attemptId = target.attemptId();
        StreakSettings.DailyStreak dailyStreak = settings.dailyStreak();
        if (dailyStreak.enabled()
                && counters.dailyStreakDays() >= dailyStreak.minDays()
                && (dailyStreak.bonusXp() > 0 || dailyStreak.bonusCoins() > 0)
                && dailyClaimAvailable(courseCohortId, studentId, attemptId,
                        StreakRewards.TYPE_DAILY_STREAK, localDay, readOnly)) {
            StudentStreakClaimEntity claim = StudentStreakClaimEntity.builder()
                    .id(UUID.randomUUID())
                    .courseCohortId(courseCohortId)
                    .userId(studentId)
                    .attemptId(attemptId)
                    .type(StreakRewards.TYPE_DAILY_STREAK)
                    .claimDate(localDay)
                    .streakLength(counters.dailyStreakDays())
                    .bonusXp(dailyStreak.bonusXp())
                    .bonusCoins(dailyStreak.bonusCoins())
                    .build();
            storeClaim(claim, awardedClaims, readOnly);
        }
    }

    private void evaluateChallengeStreakClaim(
            UUID courseCohortId,
            UUID studentId,
            UUID attemptId,
            StreakCounters counters,
            StreakSettings settings,
            List<StreakRewards.Claim> awardedClaims,
            boolean readOnly) {
        StreakSettings.ChallengeStreak challengeStreak = settings.challengeStreak();
        if (challengeStreak.enabled()
                && counters.challengeStreakCount() >= challengeStreak.minChallenges()
                && (challengeStreak.bonusXp() > 0 || challengeStreak.bonusCoins() > 0)) {
            StudentStreakClaimEntity claim = StudentStreakClaimEntity.builder()
                    .id(UUID.randomUUID())
                    .courseCohortId(courseCohortId)
                    .userId(studentId)
                    .attemptId(attemptId)
                    .type(StreakRewards.TYPE_CHALLENGE_STREAK)
                    .streakLength(counters.challengeStreakCount())
                    .bonusXp(challengeStreak.bonusXp())
                    .bonusCoins(challengeStreak.bonusCoins())
                    .build();
            storeClaim(claim, awardedClaims, readOnly);
        }
    }

    private void storeClaim(StudentStreakClaimEntity claim, List<StreakRewards.Claim> awardedClaims,
            boolean readOnly) {
        if (readOnly || claims.insertIfAbsent(claim) > 0) {
            awardedClaims.add(toRewardClaim(claim));
        }
    }

    private boolean dailyClaimAvailable(UUID courseCohortId, UUID studentId, UUID attemptId,
            String type, LocalDate localDay, boolean readOnly) {
        if (!readOnly) {
            return !claims.existsByCourseCohortIdAndUserIdAndTypeAndClaimDate(
                    courseCohortId, studentId, type, localDay);
        }
        return claims.findByCourseCohortIdAndUserIdAndTypeAndClaimDate(
                        courseCohortId, studentId, type, localDay)
                .map(claim -> claim.getAttemptId().equals(attemptId))
                .orElse(true);
    }

    private static StreakRewards.Claim toRewardClaim(StudentStreakClaimEntity claim) {
        return new StreakRewards.Claim(
                claim.getType(), claim.getStreakLength(), claim.getBonusXp(), claim.getBonusCoins());
    }

    private static boolean eligible(AttemptEntity attempt) {
        return attempt != null && attempt.getId() != null && attempt.getChallengeId() != null
                && attempt.getCourseId() != null && attempt.getStudentId() != null
                && attempt.getCategory() != ChallengeCategory.RECOVERY && !attempt.isRewardsSuppressed();
    }

    private boolean keepsStoredRewards(Optional<AttemptStreakSnapshotEntity> existingSnapshot,
            UUID attemptId, AcademicResultStatus proposedVerdict) {
        return existingSnapshot.isPresent()
                && proposedVerdict == AcademicResultStatus.PASSED
                && currentVerdict(attemptId) == AcademicResultStatus.PASSED;
    }

    private AcademicResultStatus currentVerdict(UUID attemptId) {
        return results.findByAttemptId(attemptId)
                .filter(result -> result.getDeletedAt() == null)
                .map(AttemptResultEntity::getStatus)
                .orElse(null);
    }

    private static AttemptStreakSnapshotEntity zeroSnapshot(UUID attemptId) {
        return AttemptStreakSnapshotEntity.builder()
                .attemptId(attemptId)
                .dailyPassedCount(0)
                .dailyStreakDays(0)
                .challengeStreakCount(0)
                .dailyBoostPercent(0)
                .challengeBoostPercent(0)
                .build();
    }

    private StreakRewards storedRewards(AttemptStreakSnapshotEntity snap, UUID attemptId) {
        StreakCounters counters = storedCounters(snap);
        List<StreakRewards.Claim> savedClaims = claims.findByAttemptId(attemptId).stream()
                .map(claim -> new StreakRewards.Claim(
                        claim.getType(), claim.getStreakLength(), claim.getBonusXp(), claim.getBonusCoins()))
                .toList();
        return new StreakRewards(counters, savedClaims);
    }

    private List<StreakCalculator.Entry> loadHistory(UUID courseCohortId, UUID studentId) {
        return attempts.findGradedHistoryForStreaks(courseCohortId, studentId).stream()
                .map(row -> new StreakCalculator.Entry(
                        row.getAttemptId(),
                        row.getChallengeId(),
                        row.getSubmittedAt().atZone(clock.getZone()).toInstant(),
                        row.getStatus() == AcademicResultStatus.PASSED
                                ? StreakCalculator.Outcome.PASSED
                                : StreakCalculator.Outcome.FAILED,
                        row.getCategory() == ChallengeCategory.RECOVERY))
                .toList();
    }

    private StreakCalculator.Entry toCurrentEntry(AttemptEntity attempt, AcademicResultStatus verdict) {
        StreakCalculator.Outcome outcome = verdict == AcademicResultStatus.PASSED
                ? StreakCalculator.Outcome.PASSED
                : verdict == AcademicResultStatus.FAILED
                        ? StreakCalculator.Outcome.FAILED
                        : StreakCalculator.Outcome.PENDING;
        Instant submitted = submissionInstant(attempt);
        boolean recovery = attempt.getCategory() == ChallengeCategory.RECOVERY;
        return new StreakCalculator.Entry(
                attempt.getId(), attempt.getChallengeId(), submitted, outcome, recovery);
    }

    private Instant submissionInstant(AttemptEntity attempt) {
        if (attempt.getSubmittedAt() != null) {
            return attempt.getSubmittedAt().atZone(clock.getZone()).toInstant();
        }
        if (attempt.getCompletedAt() != null) {
            return attempt.getCompletedAt().atZone(clock.getZone()).toInstant();
        }
        return clock.instant();
    }

    /**
     * Identifies who a claim is for and which attempt it belongs to.
     *
     * @param courseCohortId course cohort identifier
     * @param studentId student identifier
     * @param attemptId attempt identifier
     */
    private record ClaimTarget(UUID courseCohortId, UUID studentId, UUID attemptId) {
    }
}
