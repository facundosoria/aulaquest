package ar.edu.utn.frc.tup.p4.progress.model;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeProgressStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CourseGradeRule;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CourseGradeStatus;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;

/**
 * Final grade of a student in a course, computed from the counted grade of each challenge.
 *
 * <p>The average includes the challenges the configured {@link CourseGradeRule} selects; a
 * challenge without a counted score is left out of the average instead of counting as zero, and
 * the status stays {@link CourseGradeStatus#IN_PROGRESS} while any counted challenge is open or
 * awaits correction. {@link CourseGradeStatus#APPROVED} and {@link CourseGradeStatus#FAILED} are
 * therefore reached only once every counted challenge is resolved.
 *
 * @param finalScore average of the counted scores as a 0 to 100 percentage of each challenge scale,
 *     or {@code null} when nothing counts yet
 * @param status outcome of the student in the course
 * @param challengesTotal challenges considered for the course
 * @param challengesPassed challenges the student completed
 * @param mandatoryTotal mandatory challenges known for the course
 * @param mandatoryPassed mandatory challenges the student completed
 * @param pendingCorrection attempts of the course awaiting correction or manual grading
 */
@SuppressWarnings("PMD.CommentSize")
public record CourseGrade(
        BigDecimal finalScore,
        CourseGradeStatus status,
        int challengesTotal,
        int challengesPassed,
        int mandatoryTotal,
        int mandatoryPassed,
        int pendingCorrection) {

    /** Decimal scale shared by every course grade score. */
    public static final int SCORE_SCALE = 2;
    /** Lowest accepted course approval threshold. */
    public static final int MIN_THRESHOLD = 0;
    /** Highest accepted course approval threshold. */
    public static final int MAX_THRESHOLD = 100;

    /**
     * Validates the outcome and the counters.
     */
    public CourseGrade {
        Objects.requireNonNull(status, "status is required");
        if (challengesTotal < 0 || challengesPassed < 0 || mandatoryTotal < 0 || mandatoryPassed < 0
                || pendingCorrection < 0) {
            throw new IllegalArgumentException("course grade counters cannot be negative");
        }
    }

    /**
     * Computes the course grade of one student.
     *
     * @param challenges counted result of every challenge the course considers
     * @param rule aggregation rule applied to the counted scores
     * @param approvalThreshold score the student must reach to be approved
     * @return the computed course grade
     */
    public static CourseGrade calculate(List<ChallengeGrade> challenges, CourseGradeRule rule, int approvalThreshold) {
        Objects.requireNonNull(challenges, "challenges are required");
        Objects.requireNonNull(rule, "rule is required");
        if (approvalThreshold < MIN_THRESHOLD || approvalThreshold > MAX_THRESHOLD) {
            throw new IllegalArgumentException("approvalThreshold must be between "
                    + MIN_THRESHOLD + " and " + MAX_THRESHOLD);
        }
        List<ChallengeGrade> included = CourseGradeRule.AVERAGE_ALL == rule
                ? List.copyOf(challenges)
                : challenges.stream().filter(ChallengeGrade::mandatoryChallenge).toList();
        BigDecimal finalScore = average(included);
        return new CourseGrade(
                finalScore,
                status(challenges, included, finalScore, approvalThreshold, rule),
                challenges.size(),
                count(challenges, ChallengeGrade::passed),
                count(challenges, ChallengeGrade::mandatoryChallenge),
                count(challenges, challenge -> challenge.mandatoryChallenge() && challenge.passed()),
                count(challenges, ChallengeGrade::pendingCorrection));
    }

    private static CourseGradeStatus status(
            List<ChallengeGrade> challenges,
            List<ChallengeGrade> included,
            BigDecimal finalScore,
            int approvalThreshold,
            CourseGradeRule rule) {
        boolean started = challenges.stream()
                .anyMatch(challenge -> ChallengeProgressStatus.NOT_STARTED != challenge.status());
        if (!started) {
            return CourseGradeStatus.NOT_STARTED;
        }
        // A mandatory average cannot declare a final outcome while course obligatoriness is
        // incomplete, even if every challenge known to be mandatory has been resolved.
        boolean unknownMandatory = CourseGradeRule.AVERAGE_MANDATORY == rule
                && challenges.stream().anyMatch(challenge -> challenge.mandatory() == null);
        if (included.isEmpty() || unknownMandatory) {
            return CourseGradeStatus.IN_PROGRESS;
        }
        boolean waiting = challenges.stream().anyMatch(ChallengeGrade::pendingCorrection);
        boolean open = included.stream().anyMatch(ChallengeGrade::open);
        if (waiting || open) {
            return CourseGradeStatus.IN_PROGRESS;
        }
        // Nothing left to do: the outcome depends only on the threshold. A student whose counted
        // challenges were all resolved without a score stays FAILED with a null final score.
        boolean approved = finalScore != null
                && finalScore.compareTo(BigDecimal.valueOf(approvalThreshold)) >= 0;
        return approved ? CourseGradeStatus.APPROVED : CourseGradeStatus.FAILED;
    }

    // A challenge without a counted score is excluded, so an unresolved challenge never drags the
    // average towards zero; the status already reports that the course is not finished. Scores are
    // averaged as percentages because each challenge keeps its own max_score scale.
    private static BigDecimal average(List<ChallengeGrade> challenges) {
        List<BigDecimal> scores = challenges.stream()
                .map(ChallengeGrade::countedPercentage)
                .filter(Objects::nonNull)
                .toList();
        if (scores.isEmpty()) {
            return null;
        }
        BigDecimal total = scores.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        return total.divide(BigDecimal.valueOf(scores.size()), SCORE_SCALE, RoundingMode.HALF_UP);
    }

    private static int count(List<ChallengeGrade> challenges, Predicate<ChallengeGrade> matches) {
        return (int) challenges.stream().filter(matches).count();
    }
}
