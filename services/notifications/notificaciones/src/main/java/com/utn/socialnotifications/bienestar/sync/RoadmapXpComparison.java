package com.utn.socialnotifications.bienestar.sync;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Places every student of a course against its classmates using the experience Roadmap reports.
 *
 * <p>Roadmap only publishes the individual experience, never a comparison, so the course median and
 * the percentile are derived here from the values of the whole cohort. The percentile uses mid-rank
 * (classmates below plus half of the ties, themselves included) and only exists for cohorts that
 * reach the configured minimum; smaller courses get {@code null}, which makes the engine fall back
 * to the median plan.</p>
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor"})
public final class RoadmapXpComparison {

    /** Percentage scale. */
    private static final double HUNDRED = 100.0;

    /** Weight of a tie in the mid-rank formula. */
    private static final double TIE_WEIGHT = 0.5;

    /**
     * Utility class.
     */
    private RoadmapXpComparison() {
        // Static helper.
    }

    /**
     * Compares every student with the cohort.
     *
     * @param xpByStudent experience of every student that has one.
     * @param minCohortForPercentile smallest cohort that earns a percentile.
     * @return position of every student; empty when nobody has experience.
     */
    public static Map<UUID, XpPosition> compare(final Map<UUID, Integer> xpByStudent,
                                                final int minCohortForPercentile) {
        final Map<UUID, XpPosition> positions = new HashMap<>();
        if (xpByStudent.isEmpty()) {
            return positions;
        }
        final List<Integer> sorted = new ArrayList<>(xpByStudent.values());
        sorted.sort(Integer::compare);
        final int median = median(sorted);
        final boolean hasPercentile = sorted.size() >= minCohortForPercentile;
        for (final Map.Entry<UUID, Integer> entry : xpByStudent.entrySet()) {
            final Integer percentile = hasPercentile ? percentile(sorted, entry.getValue()) : null;
            positions.put(entry.getKey(), new XpPosition(median, percentile));
        }
        return positions;
    }

    private static int median(final List<Integer> sorted) {
        final int size = sorted.size();
        final int middle = size / 2;
        if (size % 2 == 1) {
            return sorted.get(middle);
        }
        final long sum = (long) sorted.get(middle - 1) + sorted.get(middle);
        return (int) Math.round(sum / 2.0);
    }

    private static int percentile(final List<Integer> sorted, final int xp) {
        int below = 0;
        int equal = 0;
        for (final int other : sorted) {
            if (other < xp) {
                below++;
            } else if (other == xp) {
                equal++;
            }
        }
        return (int) Math.round(HUNDRED * (below + TIE_WEIGHT * equal) / sorted.size());
    }

    /**
     * Position of one student inside the cohort.
     *
     * @param median median experience of the course.
     * @param percentile percentile of the student; null when the course is too small.
     */
    public record XpPosition(int median, Integer percentile) {
    }
}
