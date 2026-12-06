package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.attempts.model.ExperienceBreakdown;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptCriterionScoreEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptExperienceModifierEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptExperienceRowEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptCriterionScoreRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptExperienceModifierRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptExperienceRowRepository;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;

/**
 * Stores and reads the experience breakdown of a closed attempt.
 *
 * <p>The breakdown is written in the same transaction that records the award, so a stored total and
 * its explanation can never disagree. Nothing here recalculates a reward: a read returns the frozen
 * explanation or nothing at all.
 */
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class AttemptExperienceBreakdownStore {

    /** Stored rubric breakdown of the practical correction. */
    private final AttemptCriterionScoreRepository criterionScores;
    /** Stored experience rows. */
    private final AttemptExperienceRowRepository rows;
    /** Stored experience modifiers. */
    private final AttemptExperienceModifierRepository modifiers;

    /**
     * Reads the rubric contributions the award is split across.
     *
     * <p>Covers every reported criterion, including a non-applicable or zero-contribution one: those
     * rows keep their place in the breakdown at zero experience instead of disappearing.
     *
     * @param attemptId attempt identifier
     * @return rubric shares in criterion order, empty when the correction reported none
     */
    @Transactional(readOnly = true)
    public List<ExperienceBreakdown.CriterionShare> sharesOf(UUID attemptId) {
        List<AttemptCriterionScoreEntity> stored = criterionScores.findByAttemptIdOrderByCriterionId(attemptId);
        List<ExperienceBreakdown.CriterionShare> shares = new ArrayList<>(stored.size());
        for (AttemptCriterionScoreEntity criterion : stored) {
            shares.add(new ExperienceBreakdown.CriterionShare(criterion.getCriterionId(), criterion.getContribution()));
        }
        return shares;
    }

    /**
     * Replaces the stored breakdown of an attempt.
     *
     * @param attemptId attempt identifier
     * @param breakdown breakdown to store, or {@code null} to clear the stored one
     */
    @Transactional
    public void replace(UUID attemptId, ExperienceBreakdown breakdown) {
        rows.deleteByAttemptId(attemptId);
        modifiers.deleteByAttemptId(attemptId);
        if (breakdown == null) {
            return;
        }
        int position = 0;
        List<AttemptExperienceRowEntity> storedRows = new ArrayList<>(breakdown.rows().size());
        for (ExperienceBreakdown.Row row : breakdown.rows()) {
            storedRows.add(AttemptExperienceRowEntity.builder()
                    .id(UUID.randomUUID())
                    .attemptId(attemptId)
                    .rowId(row.rowId())
                    .xpAwarded(row.xpAwarded())
                    .position(position)
                    .build());
            position++;
        }
        rows.saveAll(storedRows);
        position = 0;
        List<AttemptExperienceModifierEntity> storedModifiers = new ArrayList<>(breakdown.modifiers().size());
        for (ExperienceBreakdown.Modifier modifier : breakdown.modifiers()) {
            storedModifiers.add(AttemptExperienceModifierEntity.builder()
                    .id(UUID.randomUUID())
                    .attemptId(attemptId)
                    .type(modifier.type())
                    .aiUsageScore(modifier.aiUsageScore())
                    .effect(modifier.effect())
                    .multiplier(modifier.multiplier())
                    .bonusXp(modifier.bonusXp())
                    .streakLength(modifier.streakLength())
                    .bonusCoins(modifier.bonusCoins())
                    .boostPercent(modifier.boostPercent())
                    .occurrences(modifier.occurrences())
                    .penaltyPercent(modifier.penaltyPercent())
                    .capped(modifier.capped())
                    .position(position)
                    .build());
            position++;
        }
        modifiers.saveAll(storedModifiers);
    }

    /**
     * Reads the frozen breakdown of an attempt with its awarded coins.
     *
     * @param attemptId attempt identifier
     * @param total experience actually awarded, used as the published total
     * @param totalCoins coins actually awarded, matching attempt.coins
     * @return the stored breakdown, or empty when the attempt was closed before it was recorded
     */
    @Transactional(readOnly = true)
    public Optional<ExperienceBreakdown> find(UUID attemptId, int total, BigDecimal totalCoins) {
        List<AttemptExperienceRowEntity> storedRows = rows.findByAttemptIdOrderByPosition(attemptId);
        if (storedRows.isEmpty()) {
            return Optional.empty();
        }
        List<ExperienceBreakdown.Row> publishedRows = new ArrayList<>(storedRows.size());
        for (AttemptExperienceRowEntity row : storedRows) {
            publishedRows.add(new ExperienceBreakdown.Row(row.getRowId(), row.getXpAwarded()));
        }
        List<ExperienceBreakdown.Modifier> publishedModifiers = new ArrayList<>();
        for (AttemptExperienceModifierEntity modifier : modifiers.findByAttemptIdOrderByPosition(attemptId)) {
            publishedModifiers.add(new ExperienceBreakdown.Modifier(modifier.getType(),
                    modifier.getAiUsageScore(), modifier.getEffect(), modifier.getMultiplier(), modifier.getBonusXp(),
                    modifier.getStreakLength(), modifier.getBonusCoins(), modifier.getBoostPercent(),
                    modifier.getOccurrences(), modifier.getPenaltyPercent(), modifier.getCapped()));
        }
        return Optional.of(new ExperienceBreakdown(total, totalCoins, publishedRows, publishedModifiers));
    }
}
