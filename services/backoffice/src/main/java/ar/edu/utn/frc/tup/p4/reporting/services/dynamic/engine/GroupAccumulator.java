package ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine;

import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;
import ar.edu.utn.frc.tup.p4.reporting.services.ChallengeTypes;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Counters of one group of a dynamic report (US-15). It only gives back
 * counts, sums and rates: no student id ever leaves the group.
 */
@NoArgsConstructor
final class GroupAccumulator {

    /** Factor that turns a ratio into a percentage. */
    private static final BigDecimal PERCENT = BigDecimal.valueOf(100);

    /** Decimal places of rates and averages. */
    private static final int SCALE = 2;

    /** Enrolments (course, student) with a closed attempt in the group. */
    private final Set<StudentSnapshot> activeStudents = new HashSet<>();

    /** Weeks each enrolment had a closed attempt in: the base of the pace (KPI-07). */
    private final Set<List<String>> activeStudentWeeks = new HashSet<>();

    /** Challenges passed for the pace: every type but life recovery. */
    private final Set<List<String>> passedForPace = new HashSet<>();

    /** Enrolments of the population that belong to the group today. */
    private long students;

    /** Closed attempts, completed or aborted. */
    private long attempts;

    /** Challenges (course, student, challenge) with a passed attempt. */
    private final Set<List<String>> approvedChallenges = new HashSet<>();

    /** Challenges whose last allowed attempt failed; a pass elsewhere wins. */
    private final Set<List<String>> failedChallenges = new HashSet<>();

    /** Sum of the resolution times that were informed, in seconds. */
    private BigDecimal resolutionTotal = BigDecimal.ZERO;

    /** Attempts that informed their resolution time. */
    private long resolutionCount;

    /** Sum of the XP that was informed. */
    private BigDecimal xpTotal = BigDecimal.ZERO;

    /** Attempts that informed their XP. */
    private long xpCount;

    void addStudent() {
        students++;
    }

    // The student is the enrolment already resolved for the attempt, so active
    // students use the same unit as the risk distribution and the read model.
    // week is the ISO Monday of the attempt, in the zone of the period.
    void addAttempt(StudentSnapshot student, AttemptFact fact, String week) {
        attempts++;
        activeStudents.add(student);
        activeStudentWeeks.add(keyOf(student, week));
        countChallenge(student, fact);
        countPace(student, fact);
        if (fact.resolutionSeconds() != null) {
            resolutionTotal = resolutionTotal.add(fact.resolutionSeconds());
            resolutionCount++;
        }
        if (fact.xp() != null) {
            xpTotal = xpTotal.add(fact.xp());
            xpCount++;
        }
    }

    // The rates count challenges, not attempts (US-11, catalog 15-T1): a
    // challenge is approved once any attempt passes, and failed only when its
    // last allowed attempt fails (PRD RF-DES-07). A failure with attempts left
    // keeps it open, outside the rates. Without a challenge id the attempt
    // cannot be told apart from another one, so it stays out too.
    private void countChallenge(StudentSnapshot student, AttemptFact fact) {
        if (fact.challengeId() == null || ChallengeTypes.isUnlimited(fact.challengeType())) {
            return;
        }
        List<String> challenge = keyOf(student, fact.challengeId());
        if (fact.verdict() == AttemptFact.Verdict.APPROVED) {
            approvedChallenges.add(challenge);
        } else if (fact.verdict() == AttemptFact.Verdict.DISAPPROVED && fact.lastAttempt()) {
            failedChallenges.add(challenge);
        }
    }

    // KPI-07 counts the challenges passed, once each, whatever their limit of
    // attempts: an LLM challenge is progress too, a life recovery is not.
    private void countPace(StudentSnapshot student, AttemptFact fact) {
        if (fact.challengeId() != null && fact.verdict() == AttemptFact.Verdict.APPROVED
                && !ChallengeTypes.isLifeRecovery(fact.challengeType())) {
            passedForPace.add(keyOf(student, fact.challengeId()));
        }
    }

    // List.of rejects nulls, and a snapshot can arrive without a course.
    private static List<String> keyOf(StudentSnapshot student, String third) {
        return Arrays.asList(student.courseId(), student.studentId(), third);
    }

    // Attempts come in any order, so a challenge failed and then approved
    // again is settled here: the pass wins.
    private long failedCount() {
        return failedChallenges.stream().filter(challenge -> !approvedChallenges.contains(challenge)).count();
    }

    BigDecimal studentCount() {
        return BigDecimal.valueOf(students);
    }

    // Null means there is no data to compute the metric from.
    BigDecimal valueOf(ReportMetric metric) {
        return switch (metric) {
            case ACTIVE_STUDENTS -> BigDecimal.valueOf(activeStudents.size());
            case WEEKLY_ACTIVITY -> BigDecimal.valueOf(attempts);
            case RESOLUTION_PACE -> ratio(BigDecimal.valueOf(passedForPace.size()), activeStudentWeeks.size());
            case APPROVAL_RATE -> rateOf(approvedChallenges.size());
            case FAILURE_RATE -> rateOf(failedCount());
            case AVG_RESOLUTION_TIME -> ratio(resolutionTotal, resolutionCount);
            case XP_EARNED -> xpCount == 0 ? null : xpTotal;
            default -> null;
        };
    }

    // Percentage over the settled challenges: approved plus failed.
    private BigDecimal rateOf(long part) {
        return ratio(BigDecimal.valueOf(part).multiply(PERCENT), approvedChallenges.size() + failedCount());
    }

    private static BigDecimal ratio(BigDecimal total, long count) {
        if (count == 0) {
            return null;
        }
        return total.divide(BigDecimal.valueOf(count), SCALE, RoundingMode.HALF_UP);
    }
}
