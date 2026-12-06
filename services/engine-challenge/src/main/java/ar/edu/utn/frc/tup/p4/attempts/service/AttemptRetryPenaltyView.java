package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.attempts.model.ExperienceBreakdown;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.RetryPenaltyResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.model.AttemptRewardParametersSnapshot;
import ar.edu.utn.frc.tup.p4.shared.domain.model.XpPenaltySettings;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLifeDepletionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptXpPenaltySourceEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLifeDepletionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptXpPenaltySourceRepository;
import java.time.LocalDateTime;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** Builds the retry penalty block of an attempt (D10). */
@Component
public class AttemptRetryPenaltyView {
    /** Modifier types of the retry penalty. */
    private static final Set<String> PENALTY_TYPES = Set.of(ExperienceBreakdown.RETRY_PENALTY,
            ExperienceBreakdown.LIFE_LOSS_PENALTY, ExperienceBreakdown.RECOVERY_PENALTY);
    /** Streak modifier types, which come after the challenge XP. */
    private static final Set<String> STREAK_TYPES = Set.of(ExperienceBreakdown.DAILY_STREAK_BOOST,
            ExperienceBreakdown.CHALLENGE_STREAK_BOOST, ExperienceBreakdown.DAILY_GOAL,
            ExperienceBreakdown.DAILY_STREAK, ExperienceBreakdown.CHALLENGE_STREAK);

    /** Frozen sources. */
    private final AttemptXpPenaltySourceRepository sources;
    /** Attempts named by the sources. */
    private final AttemptRepository attempts;
    /** Depletions named by the recoveries. */
    private final AttemptLifeDepletionRepository depletions;
    /** Frozen reward parameters. */
    private final RewardSnapshotReader snapshots;
    /** Zone of the published local timestamps. */
    private final Clock clock;

    /** Creates the view.
     * @param sourceRepository frozen sources
     * @param attemptRepository attempts named by the sources
     * @param depletionRepository depletions named by recoveries
     * @param snapshotReader frozen reward parameters
     * @param applicationClock zone of the published local timestamps
     */
    public AttemptRetryPenaltyView(AttemptXpPenaltySourceRepository sourceRepository,
            AttemptRepository attemptRepository, AttemptLifeDepletionRepository depletionRepository,
            RewardSnapshotReader snapshotReader, Clock applicationClock) {
        clock = applicationClock;
        sources = sourceRepository;
        attempts = attemptRepository;
        depletions = depletionRepository;
        snapshots = snapshotReader;
    }

    /** Explains the penalty of an attempt, at stake while open and applied once closed.
     * @param attempt attempt being read
     * @param breakdown frozen breakdown, null while open
     * @return the block, or null without a frozen policy or XP
     */
    public RetryPenaltyResponse of(AttemptEntity attempt, ExperienceBreakdown breakdown) {
        boolean open = attempt.getCompletedAt() == null;
        XpPenaltySettings policy = eligible(attempt, breakdown, open) ? settings(attempt) : null;
        if (policy == null) {
            return null;
        }
        if (!policy.enabled()) {
            return RetryPenaltyResponse.disabled();
        }
        Facts facts = facts(attempt);
        int requested = facts.failed().size() * policy.perRetryPercent()
                + facts.livesLost() * policy.perLifeLostPercent()
                + facts.recoveries().size() * policy.perRecoveryPercent();
        int applied = Math.min(requested, policy.maxPercent());
        RetryPenaltyResponse.Policy published = new RetryPenaltyResponse.Policy(policy.perRetryPercent(),
                policy.perLifeLostPercent(), policy.perRecoveryPercent(), policy.maxPercent());
        if (open) {
            return new RetryPenaltyResponse(true, published, null, requested, applied, requested > applied,
                    null, null, facts.failed(), facts.recoveries());
        }
        int penaltyXp = breakdown.modifiers().stream().filter(modifier -> PENALTY_TYPES.contains(modifier.type()))
                .mapToInt(ExperienceBreakdown.Modifier::bonusXp).sum();
        int awardedXp = challengeXp(breakdown);
        return new RetryPenaltyResponse(true, published, awardedXp - penaltyXp, requested, applied,
                requested > applied, penaltyXp, awardedXp, facts.failed(), facts.recoveries());
    }

    // Exams, LLM, RECOVERY, legacy and XP-less attempts have no block.
    private static boolean eligible(AttemptEntity attempt, ExperienceBreakdown breakdown, boolean open) {
        if (!Boolean.TRUE.equals(attempt.getXpPenaltySourcesFrozen()) || attempt.isExam()
                || attempt.getCategory() != ChallengeCategory.NORMAL) {
            return false;
        }
        return open || breakdown != null && !breakdown.rows().isEmpty();
    }

    private Facts facts(AttemptEntity attempt) {
        List<AttemptXpPenaltySourceEntity> rows = sources.findByAttemptIdOrderByKindAscPositionAsc(attempt.getId());
        Map<UUID, AttemptEntity> named = attempts.findAllById(rows.stream()
                        .map(AttemptXpPenaltySourceEntity::getSourceAttemptId).toList()).stream()
                .collect(Collectors.toMap(AttemptEntity::getId, Function.identity()));
        List<RetryPenaltyResponse.FailedAttempt> failed = new ArrayList<>();
        List<RetryPenaltyResponse.Recovery> recoveries = new ArrayList<>();
        for (AttemptXpPenaltySourceEntity row : rows) {
            AttemptEntity source = named.get(row.getSourceAttemptId());
            if (AttemptXpPenaltySourceEntity.RECOVERY.equals(row.getKind())) {
                recoveries.add(recovery(row, source));
            } else {
                failed.add(failure(row, source));
            }
        }
        int livesLost = (int) failed.stream().filter(RetryPenaltyResponse.FailedAttempt::lifeLost).count();
        return new Facts(failed, livesLost, recoveries);
    }

    private static RetryPenaltyResponse.FailedAttempt failure(AttemptXpPenaltySourceEntity row, AttemptEntity source) {
        return new RetryPenaltyResponse.FailedAttempt(row.getSourceAttemptId(),
                source == null ? null : source.getAttemptNumber(), row.getOutcome(),
                source == null ? null : source.getCompletedAt(), Boolean.TRUE.equals(row.getLifeLost()));
    }

    /** Counted facts of one attempt.
     * @param failed counted failures
     * @param livesLost failures with a confirmed lost life
     * @param recoveries counted recoveries
     */
    private record Facts(List<RetryPenaltyResponse.FailedAttempt> failed, int livesLost,
                         List<RetryPenaltyResponse.Recovery> recoveries) {
    }

    // Challenge XP after the penalty: rows plus modifiers before streaks.
    private static int challengeXp(ExperienceBreakdown breakdown) {
        // Rows are split at scale 2 and only their exact sum is whole.
        int rows = breakdown.rows().stream().map(ExperienceBreakdown.Row::xpAwarded)
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(0, RoundingMode.HALF_UP).intValueExact();
        int modifiers = 0;
        for (ExperienceBreakdown.Modifier modifier : breakdown.modifiers()) {
            if (STREAK_TYPES.contains(modifier.type())) {
                break;
            }
            modifiers += modifier.bonusXp();
        }
        return rows + modifiers;
    }

    private RetryPenaltyResponse.Recovery recovery(AttemptXpPenaltySourceEntity row, AttemptEntity source) {
        AttemptLifeDepletionEntity depletion = row.getDepletionId() == null
                ? null : depletions.findById(row.getDepletionId()).orElse(null);
        return new RetryPenaltyResponse.Recovery(row.getSourceAttemptId(),
                source == null ? null : source.getChallengeId(), source == null ? null : source.getCompletedAt(),
                depletion == null ? null : depletion.getAttemptId(),
                depletion == null ? null
                        : LocalDateTime.ofInstant(depletion.getDebitedAt(), clock.getZone()));
    }

    private XpPenaltySettings settings(AttemptEntity attempt) {
        try {
            AttemptRewardParametersSnapshot snapshot = snapshots.decode(attempt.getRewardParametersSnapshot());
            return snapshot.xpPenalty();
        } catch (IllegalStateException unreadable) {
            return null;
        }
    }

}
