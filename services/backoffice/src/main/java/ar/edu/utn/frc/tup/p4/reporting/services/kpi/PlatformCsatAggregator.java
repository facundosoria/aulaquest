package ar.edu.utn.frc.tup.p4.reporting.services.kpi;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Builds the platform CSAT, NPS and participation view of the ADMIN.
 * Pure: no Spring, no I/O.
 */
public final class PlatformCsatAggregator {

    /** Static rules only: it must not be instantiated. */
    private PlatformCsatAggregator() {
    }

    /**
     * Consolidates the shown courses and builds the breakdown by course.
     *
     * @param courses survey aggregate of every course, one per course
     * @param minResponses minimum answers to show values (PAR-18)
     * @return the consolidated KPIs and the breakdown, sorted by course id
     */
    public static PlatformCsatResult aggregate(List<CourseSurveyCounts> courses, int minResponses) {
        Objects.requireNonNull(courses, "courses");
        requireNoRepeatedCourse(courses);
        if (courses.isEmpty()) {
            return new PlatformCsatResult(CsatKpiCalculator.calculate(null, minResponses), List.of());
        }
        List<CourseCsatKpi> byCourse = courses.stream()
                .sorted(Comparator.comparing(CourseSurveyCounts::courseId))
                .map(course -> new CourseCsatKpi(course.courseId(),
                        CsatKpiCalculator.calculate(course.counts(), course.npsCounts(), minResponses)))
                .toList();

        List<CourseSurveyCounts> visibleCourses = courses.stream()
                .filter(c -> isVisible(c.counts(), minResponses))
                .toList();

        Optional<SurveyCounts> consolidatedCsat = visibleCourses.stream()
                .map(CourseSurveyCounts::counts)
                .reduce(PlatformCsatAggregator::merge);

        NpsCounts consolidatedNps = visibleCourses.stream()
                .map(CourseSurveyCounts::npsCounts)
                .filter(Objects::nonNull)
                .reduce(PlatformCsatAggregator::mergeNps)
                .orElse(null);

        CsatKpiResult consolidated = consolidatedCsat.isPresent()
                ? CsatKpiCalculator.calculate(consolidatedCsat.get(), consolidatedNps, minResponses)
                : CsatKpiCalculator.calculate(new SurveyCounts(0, 0, 0, 0, 0, 0, true), minResponses);

        return new PlatformCsatResult(consolidated, byCourse);
    }

    /**
     * Tells whether a course satisfies the sample size and closed criteria (R2, R3).
     *
     * @param counts survey counts of the course
     * @param minResponses minimum sample threshold
     * @return true if visible
     */
    private static boolean isVisible(SurveyCounts counts, int minResponses) {
        return counts != null && counts.sampleSize() >= minResponses && counts.surveyClosed();
    }

    /**
     * Requires every course to appear once.
     *
     * @param courses survey aggregate of every course
     * @throws IllegalArgumentException if a course id is repeated
     */
    private static void requireNoRepeatedCourse(List<CourseSurveyCounts> courses) {
        Set<String> seen = new HashSet<>();
        for (CourseSurveyCounts course : courses) {
            if (!seen.add(course.courseId())) {
                throw new IllegalArgumentException("Course appears more than once: " + course.courseId());
            }
        }
    }

    /**
     * Adds two survey aggregates.
     *
     * @param first one aggregate
     * @param second another aggregate
     * @return the aggregate with the counts added, closed only if both are closed
     */
    private static SurveyCounts merge(SurveyCounts first, SurveyCounts second) {
        Integer eligible = null;
        if (first.eligibleStudents() != null || second.eligibleStudents() != null) {
            eligible = (first.eligibleStudents() != null ? first.eligibleStudents() : 0)
                    + (second.eligibleStudents() != null ? second.eligibleStudents() : 0);
        }
        Integer submissions = null;
        if (first.submissions() != null || second.submissions() != null) {
            submissions = (first.submissions() != null ? first.submissions() : 0)
                    + (second.submissions() != null ? second.submissions() : 0);
        }
        return new SurveyCounts(first.oneStar() + second.oneStar(), first.twoStars() + second.twoStars(),
                first.threeStars() + second.threeStars(), first.fourStars() + second.fourStars(),
                first.fiveStars() + second.fiveStars(), first.abstentions() + second.abstentions(),
                first.surveyClosed() && second.surveyClosed(), eligible, submissions);
    }

    /**
     * Adds two NPS aggregates.
     *
     * @param first first NPS aggregate
     * @param second second NPS aggregate
     * @return sum of score counts
     */
    private static NpsCounts mergeNps(NpsCounts first, NpsCounts second) {
        return new NpsCounts(
                first.score1() + second.score1(),
                first.score2() + second.score2(),
                first.score3() + second.score3(),
                first.score4() + second.score4(),
                first.score5() + second.score5(),
                first.score6() + second.score6(),
                first.score7() + second.score7(),
                first.score8() + second.score8(),
                first.score9() + second.score9(),
                first.score10() + second.score10()
        );
    }
}
