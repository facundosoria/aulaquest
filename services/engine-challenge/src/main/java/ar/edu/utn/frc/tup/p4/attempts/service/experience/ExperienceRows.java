package ar.edu.utn.frc.tup.p4.attempts.service.experience;

import ar.edu.utn.frc.tup.p4.attempts.model.ExperienceBreakdown;
import ar.edu.utn.frc.tup.p4.attempts.model.ExperienceBreakdown.CriterionShare;
import ar.edu.utn.frc.tup.p4.attempts.model.ExperienceBreakdown.DimensionShare;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.Xp;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** Splits awarded experience across the shares that explain it. */
public final class ExperienceRows {

    /** Decimal scale of the experience split across rows. */
    private static final int ROW_SCALE = 2;

    private ExperienceRows() {
    }

    /** Splits the raw proportional amount across the shares that explain it.
     * The largest share absorbs the rounding residual, so the rows add up.
     * @param total raw proportional XP before modifiers
     * @param shares criterion contributions, empty when none were reported
     * @return XP rows using the official split and rounding rule
     */
    public static List<ExperienceBreakdown.Row> split(Xp total, List<CriterionShare> shares) {
        return split(total, shares, CriterionShare::contribution, CriterionShare::criterionId,
                "criterion-");
    }

    /** Applies the same split to the practical dimension contributions.
     * @param total raw proportional XP before modifiers
     * @param shares dimension contributions
     * @return XP rows using the official split and rounding rule
     */
    public static List<ExperienceBreakdown.Row> splitDimensions(Xp total, List<DimensionShare> shares) {
        return split(total, shares, DimensionShare::contribution, DimensionShare::dimension,
                "dimension-");
    }

    private static <T> List<ExperienceBreakdown.Row> split(Xp total, List<T> shares,
            Function<T, BigDecimal> contributionOf, Function<T, String> idOf, String prefix) {
        if (shares == null || shares.isEmpty()) {
            return List.of(baseRow(total));
        }
        List<BigDecimal> contributions = new ArrayList<>(shares.size());
        BigDecimal contributed = BigDecimal.ZERO;
        for (T share : shares) {
            BigDecimal rawContribution = contributionOf.apply(share);
            BigDecimal contribution = rawContribution == null ? BigDecimal.ZERO : rawContribution;
            contributions.add(contribution);
            contributed = contributed.add(contribution);
        }
        if (contributed.signum() <= 0) {
            return List.of(baseRow(total));
        }
        BigDecimal pool = BigDecimal.valueOf(total.points());
        List<BigDecimal> awarded = new ArrayList<>(shares.size());
        BigDecimal assigned = BigDecimal.ZERO;
        int largest = 0;
        for (int index = 0; index < contributions.size(); index++) {
            BigDecimal xp = pool.multiply(contributions.get(index))
                    .divide(contributed, ROW_SCALE, RoundingMode.HALF_UP);
            awarded.add(xp);
            assigned = assigned.add(xp);
            if (contributions.get(index).compareTo(contributions.get(largest)) > 0) {
                largest = index;
            }
        }
        awarded.set(largest, awarded.get(largest).add(pool.subtract(assigned)));
        List<ExperienceBreakdown.Row> rows = new ArrayList<>(shares.size());
        for (int index = 0; index < shares.size(); index++) {
            rows.add(new ExperienceBreakdown.Row(prefix + idOf.apply(shares.get(index)), awarded.get(index)));
        }
        return rows;
    }

    private static ExperienceBreakdown.Row baseRow(Xp total) {
        return new ExperienceBreakdown.Row(ExperienceBreakdown.BASE_ROW,
                BigDecimal.valueOf(total.points()).setScale(ROW_SCALE, RoundingMode.UNNECESSARY));
    }
}
