package com.utn.tpi.roadmap.services.dashboard;

import com.utn.tpi.roadmap.dtos.StudentDashboardDtos.CourseAverage;
import com.utn.tpi.roadmap.dtos.StudentDashboardDtos.CourseComparison;
import com.utn.tpi.roadmap.models.RankingEntry;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** Reuses the ranking snapshot without additional queries or network calls. */
@Service
@RequiredArgsConstructor
public class CourseComparisonService {
    /** Shared dashboard privacy threshold (#309). */
    private final DashboardProperties properties;

    /** Computes a comparison within the exact scope and group of a ranking.
     * @param ranking active enrolled students, already ranked
     * @param percentile own existing percentile, or null for staff
     * @return anonymous statistics and their availability
     */
    public CourseComparison compare(List<RankingEntry> ranking, Integer percentile) {
        if (ranking.isEmpty()) {
            return new CourseComparison(null, "NO_DATA");
        }
        if (ranking.size() < properties.minSample()) {
            return new CourseComparison(null, "INSUFFICIENT_SAMPLE");
        }
        long[] xp = ranking.stream().mapToLong(RankingEntry::totalXp).sorted().toArray();
        int middle = xp.length / 2;
        // Divide before adding to avoid overflowing a long for large XP balances.
        double median = xp.length % 2 == 0 ? xp[middle - 1] / 2.0 + xp[middle] / 2.0 : xp[middle];
        double average = ranking.stream().mapToDouble(RankingEntry::totalXp).average().orElseThrow();
        return new CourseComparison(new CourseAverage(average, median, percentile), "AVAILABLE");
    }
}
