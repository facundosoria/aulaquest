package ar.edu.utn.frc.tup.p4.attempts.service.experience;

import ar.edu.utn.frc.tup.p4.attempts.model.ExperienceBreakdown;
import ar.edu.utn.frc.tup.p4.attempts.model.ReservedItemSnapshot;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.ExperienceAdjustment;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.ExperienceAward;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.ExperienceGrade;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.ExperienceInput;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.ModifierDetails;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.Percent;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.Xp;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * Pure experience rule for one closed attempt: fixed steps in a ledger, so the
 * total is their sum. Order: rows, AI, cap, item, cap, penalty, streaks.
 */
public final class ExperienceEngine {

    /** One hundred, the percent base and the top of the score scale. */
    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);

    /** Decimal scale of the AI usage delta, fixed by the PAR-05 agreement. */
    private static final int AI_FACTOR_SCALE = 4;

    /** Neutral tutor usage score. */
    private static final BigDecimal AI_NEUTRAL_SCORE = BigDecimal.valueOf(50);

    private ExperienceEngine() {
    }

    /** Calculates the award of one closed attempt.
     * @param input frozen grade, adjustment, streak, and penalty inputs
     * @return awarded experience and the breakdown that explains it
     * @throws IllegalArgumentException when the score or maximum is unusable
     */
    public static ExperienceAward award(ExperienceInput input) {
        Objects.requireNonNull(input, "input");
        ExperienceGrade grade = input.grade();
        if (grade.verdict() != AcademicResultStatus.PASSED
                || grade.category() == ChallengeCategory.RECOVERY) {
            return ExperienceAward.none();
        }
        if (grade.score() == null || grade.maximum() == null || grade.maximum().points() < 0) {
            throw new IllegalArgumentException("Proportional XP requires a score and a non-negative maximum");
        }
        Percent score = Percent.clamped(grade.score());
        Xp cap = cap(grade.maximum(), score);
        ExperienceLedger ledger = new ExperienceLedger(Xp.ZERO);
        Xp rows = scaled(grade, score, BigDecimal.ONE);
        ledger.addRows(rows, ExperienceRows.split(rows, input.adjustment().shares()));
        Xp afterAi = aiStep(input, grade, score, cap, rows, ledger);
        itemStep(input.adjustment(), cap, afterAi, ledger);
        // The penalty follows the item and its cap (D2).
        if (grade.category() == ChallengeCategory.NORMAL && !grade.exam()) {
            ExperiencePenalty.apply(ledger, ledger.award().experience(), input.penaltyPolicy(),
                    input.penaltyHistory());
        }
        ExperienceAward award = ledger.award();
        return input.streaks() == null ? award : ExperienceStreaks.apply(award, input.streaks());
    }

    private static Xp cap(Xp maximum, Percent score) {
        return score.isTop() ? maximum : Xp.of(Math.max(0, maximum.points() - 1));
    }

    /** Rounds the maximum scaled by the grade and the factor, HALF_UP once.
     * @param grade academic facts with the maximum
     * @param score grade as a percentage of the rubric total
     * @param factor AI factor applied on top of the grade
     * @return rounded whole points
     */
    private static Xp scaled(ExperienceGrade grade, Percent score, BigDecimal factor) {
        return Xp.rounded(BigDecimal.valueOf(grade.maximum().points())
                .multiply(score.value())
                .multiply(factor)
                .divide(ONE_HUNDRED));
    }

    private static Xp aiStep(ExperienceInput input, ExperienceGrade grade, Percent score, Xp cap, Xp rows,
            ExperienceLedger ledger) {
        ExperienceAdjustment adjustment = input.adjustment();
        BigDecimal factor = BigDecimal.ONE.add(
                aiDelta(adjustment.aiUsageScore(), adjustment.aiBonusPenaltyPercent()));
        Xp target = scaled(grade, score, factor);
        Xp afterAi = target.atMost(cap);
        if (adjustment.aiUsageScore() != null) {
            ledger.add(ExperienceBreakdown.AI_ADJUSTMENT, target.minus(rows),
                    ModifierDetails.ai(adjustment.aiUsageScore()));
        }
        if (afterAi.points() != target.points()) {
            ledger.add(ExperienceBreakdown.CAP, afterAi.minus(target), ModifierDetails.NONE);
        }
        return afterAi;
    }

    private static void itemStep(ExperienceAdjustment adjustment, Xp cap, Xp afterAi,
            ExperienceLedger ledger) {
        Xp afterItems = ExperienceItems.apply(afterAi, adjustment.itemEffects()).atMost(cap);
        ReservedItemSnapshot boost = ExperienceItems.firstMultiplier(adjustment.itemEffects());
        if (boost != null) {
            ledger.add(ExperienceBreakdown.ITEM_XP_BOOST, afterItems.minus(afterAi),
                    ModifierDetails.item(boost));
        }
    }

    /** Continuous PAR-05 delta around the neutral tutor score.
     * @param aiUsageScore tutor rubric score, null when the tutor was not used
     * @param aiBonusPenaltyPercent frozen PAR-05 percent
     * @return additive AI delta, zero when the score or percent is not usable
     */
    static BigDecimal aiDelta(BigDecimal aiUsageScore, int aiBonusPenaltyPercent) {
        if (aiUsageScore == null || aiBonusPenaltyPercent <= 0) {
            return BigDecimal.ZERO;
        }
        BigDecimal maxDelta = BigDecimal.valueOf(aiBonusPenaltyPercent)
                .divide(ONE_HUNDRED, AI_FACTOR_SCALE, RoundingMode.HALF_UP);
        BigDecimal ratio = aiUsageScore.subtract(AI_NEUTRAL_SCORE)
                .divide(AI_NEUTRAL_SCORE, AI_FACTOR_SCALE, RoundingMode.HALF_UP);
        return ratio.multiply(maxDelta).setScale(AI_FACTOR_SCALE, RoundingMode.HALF_UP);
    }
}
