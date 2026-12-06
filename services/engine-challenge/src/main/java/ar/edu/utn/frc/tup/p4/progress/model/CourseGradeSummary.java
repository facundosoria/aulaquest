package ar.edu.utn.frc.tup.p4.progress.model;

import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeScoreDistributionResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeSummaryChallengeResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeSummaryFinalScoreResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeSummaryResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeSummaryStudentsResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeProgressStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CourseGradeRule;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CourseGradeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CourseGradeSummaryStatus;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Pure calculation and aggregation of course grade summary metrics.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass", "PMD.TooManyMethods"})
public final class CourseGradeSummary {

    /** Percentage factor (100%). */
    private static final BigDecimal HUNDRED = new BigDecimal("100.00");
    /** Decimal scale for average and rate metrics. */
    private static final int METRIC_SCALE = 2;
    /** Score boundary for 0-19 range. */
    private static final BigDecimal RANGE_20 = new BigDecimal("20.00");
    /** Score boundary for 20-39 range. */
    private static final BigDecimal RANGE_40 = new BigDecimal("40.00");
    /** Score boundary for 40-59 range. */
    private static final BigDecimal RANGE_60 = new BigDecimal("60.00");
    /** Score boundary for 60-79 range. */
    private static final BigDecimal RANGE_80 = new BigDecimal("80.00");

    private CourseGradeSummary() {
    }

    /**
     * Input context for calculating cohort challenge metrics.
     *
     * @param challengeId unique identifier of the challenge
     * @param title title of the challenge version
     * @param mandatory whether the challenge is mandatory in the course
     * @param studentGrades grades of each student for this challenge
     * @param attemptDurationsById duration in seconds of each attempt by its id
     * @param annulledAttempts count of normal attempts cancelled by staff
     */
    public record ChallengeAggregationInput(
            UUID challengeId,
            String title,
            Boolean mandatory,
            List<ChallengeGrade> studentGrades,
            Map<UUID, Long> attemptDurationsById,
            int annulledAttempts) {
    }

    /**
     * Calculates the complete course grade summary of the students that were read.
     *
     * @param courseId course cohort identifier
     * @param rule aggregation rule applied
     * @param approvalThreshold approval threshold applied
     * @param studentGrades computed course grades for each student in the scope
     * @param challengeInputs inputs for challenge metric aggregations
     * @param generatedAt instant of summary calculation
     * @return course grade summary response
     */
    public static CourseGradeSummaryResponse calculate(
            UUID courseId,
            CourseGradeRule rule,
            int approvalThreshold,
            List<CourseGrade> studentGrades,
            List<ChallengeAggregationInput> challengeInputs,
            Instant generatedAt) {
        return calculate(courseId, rule, approvalThreshold, studentGrades, challengeInputs, generatedAt, null);
    }

    /**
     * Calculates the complete course grade summary against an enrolled denominator.
     *
     * <p>The engine only knows the students with attempts. When the caller reports how many students are
     * enrolled, the ones the engine has not seen count as not started and the total is the larger of both.
     *
     * @param courseId course cohort identifier
     * @param rule aggregation rule applied
     * @param approvalThreshold approval threshold applied
     * @param studentGrades computed course grades for each student in the scope
     * @param challengeInputs inputs for challenge metric aggregations
     * @param generatedAt instant of summary calculation
     * @param enrolledCount students enrolled in the course, or {@code null} to count only the ones read
     * @return course grade summary response
     */
    public static CourseGradeSummaryResponse calculate(
            UUID courseId,
            CourseGradeRule rule,
            int approvalThreshold,
            List<CourseGrade> studentGrades,
            List<ChallengeAggregationInput> challengeInputs,
            Instant generatedAt,
            Integer enrolledCount) {
        Objects.requireNonNull(courseId, "courseId is required");
        Objects.requireNonNull(rule, "rule is required");
        Objects.requireNonNull(studentGrades, "studentGrades is required");
        Objects.requireNonNull(challengeInputs, "challengeInputs is required");
        Objects.requireNonNull(generatedAt, "generatedAt is required");

        if (studentGrades.isEmpty()) {
            return emptySummary(courseId, rule, approvalThreshold, generatedAt, enrolledCount);
        }

        CourseGradeSummaryStudentsResponse students = calculateStudents(studentGrades, enrolledCount);
        CourseGradeSummaryFinalScoreResponse finalScore = calculateFinalScores(studentGrades);
        List<CourseGradeSummaryChallengeResponse> challenges = calculateChallenges(challengeInputs);

        return new CourseGradeSummaryResponse(
                courseId,
                generatedAt,
                CourseGradeSummaryStatus.AVAILABLE,
                rule,
                approvalThreshold,
                students,
                finalScore,
                challenges);
    }

    private static CourseGradeSummaryResponse emptySummary(
            UUID courseId,
            CourseGradeRule rule,
            int approvalThreshold,
            Instant generatedAt,
            Integer enrolledCount) {
        int enrolled = enrolledCount == null ? 0 : enrolledCount;
        CourseGradeSummaryStudentsResponse emptyStudents =
                new CourseGradeSummaryStudentsResponse(enrolled, 0, 0, 0, enrolled, 0);
        CourseGradeScoreDistributionResponse emptyDistribution =
                new CourseGradeScoreDistributionResponse(0, 0, 0, 0, 0);
        CourseGradeSummaryFinalScoreResponse emptyFinalScore =
                new CourseGradeSummaryFinalScoreResponse(null, null, emptyDistribution);
        return new CourseGradeSummaryResponse(
                courseId,
                generatedAt,
                CourseGradeSummaryStatus.NO_DATA,
                rule,
                approvalThreshold,
                emptyStudents,
                emptyFinalScore,
                List.of());
    }

    private static CourseGradeSummaryStudentsResponse calculateStudents(List<CourseGrade> grades, Integer enrolledCount) {
        int approved = 0;
        int failed = 0;
        int inProgress = 0;
        int notStarted = 0;
        int pendingCorrectionAttempts = 0;

        for (CourseGrade grade : grades) {
            pendingCorrectionAttempts += grade.pendingCorrection();
            if (grade.status() == CourseGradeStatus.APPROVED) {
                approved++;
            } else if (grade.status() == CourseGradeStatus.FAILED) {
                failed++;
            } else if (grade.status() == CourseGradeStatus.IN_PROGRESS) {
                inProgress++;
            } else if (grade.status() == CourseGradeStatus.NOT_STARTED) {
                notStarted++;
            }
        }

        // The enrolled students the engine never saw have not started anything.
        int total = enrolledCount == null ? grades.size() : Math.max(enrolledCount, grades.size());
        notStarted += total - grades.size();

        return new CourseGradeSummaryStudentsResponse(
                total,
                approved,
                failed,
                inProgress,
                notStarted,
                pendingCorrectionAttempts);
    }

    private static CourseGradeSummaryFinalScoreResponse calculateFinalScores(List<CourseGrade> grades) {
        List<BigDecimal> validScores = grades.stream()
                .map(CourseGrade::finalScore)
                .filter(Objects::nonNull)
                .sorted()
                .toList();

        if (validScores.isEmpty()) {
            return new CourseGradeSummaryFinalScoreResponse(
                    null,
                    null,
                    new CourseGradeScoreDistributionResponse(0, 0, 0, 0, 0));
        }

        BigDecimal average = calculateAverage(validScores);
        BigDecimal median = calculateMedian(validScores);
        CourseGradeScoreDistributionResponse distribution = calculateDistribution(validScores);

        return new CourseGradeSummaryFinalScoreResponse(average, median, distribution);
    }

    private static BigDecimal calculateAverage(List<BigDecimal> scores) {
        BigDecimal sum = BigDecimal.ZERO;
        for (BigDecimal score : scores) {
            sum = sum.add(score);
        }
        return sum.divide(BigDecimal.valueOf(scores.size()), METRIC_SCALE, RoundingMode.HALF_UP);
    }

    private static BigDecimal calculateMedian(List<BigDecimal> sortedScores) {
        int size = sortedScores.size();
        if (size % 2 != 0) {
            return sortedScores.get(size / 2).setScale(METRIC_SCALE, RoundingMode.HALF_UP);
        }
        BigDecimal mid1 = sortedScores.get((size / 2) - 1);
        BigDecimal mid2 = sortedScores.get(size / 2);
        return mid1.add(mid2).divide(BigDecimal.valueOf(2), METRIC_SCALE, RoundingMode.HALF_UP);
    }

    private static CourseGradeScoreDistributionResponse calculateDistribution(List<BigDecimal> scores) {
        int r0To19 = 0;
        int r20To39 = 0;
        int r40To59 = 0;
        int r60To79 = 0;
        int r80To100 = 0;

        for (BigDecimal score : scores) {
            if (score.compareTo(RANGE_20) < 0) {
                r0To19++;
            } else if (score.compareTo(RANGE_40) < 0) {
                r20To39++;
            } else if (score.compareTo(RANGE_60) < 0) {
                r40To59++;
            } else if (score.compareTo(RANGE_80) < 0) {
                r60To79++;
            } else {
                r80To100++;
            }
        }

        return new CourseGradeScoreDistributionResponse(r0To19, r20To39, r40To59, r60To79, r80To100);
    }

    private static List<CourseGradeSummaryChallengeResponse> calculateChallenges(
            List<ChallengeAggregationInput> inputs) {
        List<CourseGradeSummaryChallengeResponse> results = new ArrayList<>();
        for (ChallengeAggregationInput input : inputs) {
            results.add(calculateChallenge(input));
        }
        return Collections.unmodifiableList(results);
    }

    private static CourseGradeSummaryChallengeResponse calculateChallenge(ChallengeAggregationInput input) {
        List<ChallengeGrade> activeGrades = input.studentGrades().stream()
                .filter(grade -> grade.status() != ChallengeProgressStatus.NOT_STARTED || grade.attemptsUsed() > 0)
                .toList();

        BigDecimal approvalRatePct = null;
        BigDecimal averageAttempts = null;

        if (!activeGrades.isEmpty()) {
            long passedCount = activeGrades.stream().filter(ChallengeGrade::passed).count();
            approvalRatePct = BigDecimal.valueOf(passedCount)
                    .multiply(HUNDRED)
                    .divide(BigDecimal.valueOf(activeGrades.size()), METRIC_SCALE, RoundingMode.HALF_UP);

            long totalAttempts = 0;
            for (ChallengeGrade grade : activeGrades) {
                totalAttempts += grade.attemptsUsed();
            }
            averageAttempts = BigDecimal.valueOf(totalAttempts)
                    .divide(BigDecimal.valueOf(activeGrades.size()), METRIC_SCALE, RoundingMode.HALF_UP);
        }

        int lateSubmissions = (int) input.studentGrades().stream()
                .filter(ChallengeGrade::late)
                .count();

        int pendingCorrection = (int) input.studentGrades().stream()
                .filter(ChallengeGrade::pendingCorrection)
                .count();

        Long avgResolutionSeconds = calculateAvgResolutionSeconds(
                input.studentGrades(), input.attemptDurationsById());

        // A student that passed is never also counted as failed, whatever a later attempt says.
        // A student with a pending retry after passing or failing is counted once in submitted.
        int passedStudents = (int) input.studentGrades().stream().filter(CourseGradeSummary::passedCell).count();
        int failedStudents = (int) input.studentGrades().stream()
                .filter(grade -> !passedCell(grade) && failedCell(grade))
                .count();
        int pendingOnlyStudents = (int) input.studentGrades().stream()
                .filter(grade -> !passedCell(grade) && !failedCell(grade) && grade.pendingCorrection())
                .count();

        return new CourseGradeSummaryChallengeResponse(
                input.challengeId(),
                input.title(),
                input.mandatory(),
                approvalRatePct,
                averageAttempts,
                avgResolutionSeconds,
                lateSubmissions,
                pendingCorrection,
                input.annulledAttempts(),
                passedStudents,
                failedStudents,
                passedStudents + failedStudents + pendingOnlyStudents);
    }

    // A cell passed with a PASSED verdict or a completed challenge.
    private static boolean passedCell(ChallengeGrade grade) {
        return grade.verdict() == AcademicResultStatus.PASSED || grade.status() == ChallengeProgressStatus.COMPLETED;
    }

    // A cell failed with a FAILED verdict or a failed challenge.
    private static boolean failedCell(ChallengeGrade grade) {
        return grade.verdict() == AcademicResultStatus.FAILED || grade.status() == ChallengeProgressStatus.FAILED;
    }

    private static Long calculateAvgResolutionSeconds(
            List<ChallengeGrade> studentGrades,
            Map<UUID, Long> attemptDurationsById) {
        if (attemptDurationsById == null || attemptDurationsById.isEmpty()) {
            return null;
        }

        List<Long> durations = new ArrayList<>();
        for (ChallengeGrade grade : studentGrades) {
            UUID countedId = grade.countedAttemptId();
            if (countedId != null) {
                Long duration = attemptDurationsById.get(countedId);
                if (duration != null) {
                    durations.add(duration);
                }
            }
        }

        if (durations.isEmpty()) {
            return null;
        }

        long sum = 0;
        for (Long d : durations) {
            sum += d;
        }
        return Math.round((double) sum / durations.size());
    }
}
