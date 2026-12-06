package com.utn.tpi.roadmap.services.dashboard;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.dtos.StudentDashboardDtos.CourseComparison;
import com.utn.tpi.roadmap.models.RankingEntry;
import com.utn.tpi.roadmap.models.RankingOrder;
import com.utn.tpi.roadmap.services.RankingRules;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

/** Mathematical and privacy boundaries of the personal comparison. */
class CourseComparisonServiceTest {
    private final CourseComparisonService service = new CourseComparisonService(new DashboardProperties(5));

    @Test
    void includesZeroXpAndComputesOddMedian() {
        CourseComparison result = service.compare(rows(900, 0, 100, 200, 300), 72);
        assertThat(result.status()).isEqualTo("AVAILABLE");
        assertThat(result.courseAverage().xpAverage()).isEqualTo(300.0);
        assertThat(result.courseAverage().xpMedian()).isEqualTo(200.0);
        assertThat(result.courseAverage().percentile()).isEqualTo(72);
    }

    @Test
    void averagesTheTwoCentralValuesRegardlessOfRankingOrder() {
        var result = service.compare(rows(1000, 2, 800, 4, 400, 6), null);
        assertThat(result.courseAverage().xpMedian()).isEqualTo(203.0);
        assertThat(result.courseAverage().percentile()).isNull();
    }

    @Test
    void suppressesComparisonBelowThresholdIncludingOwnPercentile() throws Exception {
        var result = service.compare(rows(10, 20, 30, 40), 100);
        assertThat(result.courseAverage()).isNull();
        assertThat(new ObjectMapper().writeValueAsString(result))
                .contains("\"course_average\":null", "INSUFFICIENT_SAMPLE")
                .doesNotContain("percentile", "student_id");
    }

    @Test
    void distinguishesAnEmptyPopulationFromKnownZeroBalances() {
        assertThat(service.compare(List.of(), null).status()).isEqualTo("NO_DATA");
        var result = service.compare(rows(0, 0, 0, 0, 0), 100);
        assertThat(result.status()).isEqualTo("AVAILABLE");
        assertThat(result.courseAverage().xpAverage()).isZero();
    }

    @Test
    void doesNotOverflowWhenAddingCentralValues() {
        var result = service.compare(rows(Long.MAX_VALUE, Long.MAX_VALUE, Long.MAX_VALUE,
                Long.MAX_VALUE, Long.MAX_VALUE, Long.MAX_VALUE), 100);
        assertThat(result.courseAverage().xpMedian()).isEqualTo((double) Long.MAX_VALUE);
        assertThat(result.courseAverage().xpAverage()).isEqualTo((double) Long.MAX_VALUE);
    }

    @Test
    void copiesTheExistingPercentileIncludingSharedPositions() {
        var ranked = RankingRules.rank(rows(100, 100, 40, 20, 0), RankingOrder.XP);
        assertThat(ranked.get(0).position()).isEqualTo(ranked.get(1).position());
        assertThat(service.compare(ranked, ranked.get(1).percentile()).courseAverage().percentile())
                .isEqualTo(ranked.get(1).percentile());
    }

    private static List<RankingEntry> rows(long... xp) {
        return Arrays.stream(xp).mapToObj(value -> new RankingEntry(UUID.randomUUID(), value, null,
                new RankingEntry.Tiebreak(0, 0, 0, null), RankingEntry.Standing.UNRANKED)).toList();
    }
}
