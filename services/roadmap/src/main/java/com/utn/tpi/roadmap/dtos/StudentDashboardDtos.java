package com.utn.tpi.roadmap.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** Production contracts for the student's XP dashboard (#310). */
@SuppressWarnings("PMD.CommentSize")
public interface StudentDashboardDtos {
    /** Anonymous comparison with the population of the ranking.
     * @param xpAverage arithmetic mean including enrolled students with zero XP
     * @param xpMedian arithmetic median
     * @param percentile existing ranking percentile; null for the staff aggregate
     */
    record CourseAverage(@JsonProperty("xp_average") double xpAverage,
                         @JsonProperty("xp_median") double xpMedian, Integer percentile) { }

    /** Comparison availability, independent of the ranking's freshness.
     * @param courseAverage null without data or below the sample threshold
     * @param status AVAILABLE, NO_DATA or INSUFFICIENT_SAMPLE
     */
    record CourseComparison(@JsonProperty("course_average") CourseAverage courseAverage,
                            @JsonProperty("course_average_status") String status) { }

    /** XP earned in one ISO week, not a cumulative balance.
     * @param period ISO week-based year and week
     * @param xp net course XP recorded in the selected part of the week
     */
    record XpPoint(String period, long xp) { }

    /** Personal weekly series; empty with NO_DATA when no movements exist.
     * @param generatedAt UTC computation time
     * @param granularity supported granularity
     * @param from first inclusive local date
     * @param to last inclusive local date
     * @param status AVAILABLE or NO_DATA
     * @param points chronological weekly XP
     */
    record StudentXpTimeline(@JsonProperty("generated_at") Instant generatedAt, String granularity,
                             LocalDate from, LocalDate to, String status, List<XpPoint> points) { }
}
