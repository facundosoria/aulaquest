package ar.edu.utn.frc.tup.p4.reporting.services.kpi;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Computes the CSAT, NPS and participation KPIs applying the anonymity rules,
 * which are the same for every role: values need the PAR-18 minimum sample and a
 * closed survey (RF-ENC-13). Pure: no Spring, no I/O.
 */
@SuppressWarnings("PMD.CommentSize")
public final class CsatKpiCalculator {

    /** Lowest valid PAR-18: it is a positive integer. */
    private static final int LOWEST_MINIMUM = 1;

    /** Reference target of the satisfaction KPI, in percent. */
    private static final BigDecimal SATISFACTION_TARGET = CsatTargets.DEFAULT_SATISFACTION_TARGET;

    /** Reference target of the detractors KPI, in percent. */
    private static final BigDecimal DETRACTORS_TARGET = CsatTargets.DEFAULT_DETRACTORS_TARGET;

    /** Reference targets aggregate. */
    private static final CsatTargets TARGETS = CsatTargets.defaults();

    /** Factor that turns a ratio into a percentage. */
    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);

    /** Decimals of a percentage. */
    private static final int PERCENT_SCALE = 1;

    /** Static rules only: it must not be instantiated. */
    private CsatKpiCalculator() {
    }

    /**
     * Computes the CSAT KPIs of one course without NPS metrics.
     *
     * @param counts survey aggregate, or null when T02 sent none
     * @param minResponses minimum answers to show values (PAR-18)
     * @return the KPIs, or why they are hidden
     */
    public static CsatKpiResult calculate(SurveyCounts counts, int minResponses) {
        return calculate(counts, null, minResponses);
    }

    /**
     * Computes the CSAT, NPS and participation KPIs of one course.
     *
     * @param counts survey aggregate, or null when T02 sent none
     * @param npsCounts NPS aggregate, or null when not present
     * @param minResponses minimum answers to show values (PAR-18)
     * @return the KPIs, or why they are hidden
     */
    public static CsatKpiResult calculate(SurveyCounts counts, NpsCounts npsCounts, int minResponses) {
        requirePositiveMinimum(minResponses);
        if (counts == null) {
            return hidden(KpiStatus.NO_DATA, 0, null);
        }
        int responses = counts.responses();
        int sampleSize = counts.sampleSize();
        if (sampleSize < minResponses) {
            return hidden(KpiStatus.INSUFFICIENT_SAMPLE, responses, counts.submissions());
        }
        if (!counts.surveyClosed()) {
            return hidden(KpiStatus.AVAILABLE_AFTER_COURSE_CLOSE, responses, counts.submissions());
        }
        return available(counts, npsCounts, responses, minResponses);
    }

    /**
     * Requires PAR-18 to be a positive integer.
     *
     * @param minResponses minimum answers to show values
     */
    private static void requirePositiveMinimum(int minResponses) {
        if (minResponses < LOWEST_MINIMUM) {
            throw new IllegalArgumentException("PAR-18 must be a positive integer, got " + minResponses);
        }
    }

    /**
     * Builds the KPIs of a sample that can be shown.
     *
     * @param counts survey aggregate
     * @param npsCounts NPS aggregate, or null
     * @param responses emitted star answers; zero when the survey has no CSAT block or everyone abstained
     * @param minResponses minimum answers to show values (PAR-18)
     * @return the visible KPIs
     */
    private static CsatKpiResult available(SurveyCounts counts, NpsCounts npsCounts, int responses,
                                           int minResponses) {
        // The sample is measured on people (R3), so a closed survey can pass the minimum with no star
        // answer: its template had no CSAT scale, or everyone abstained. There is no share to compute
        // and no distribution to show, as in contract §7.3, and dividing by zero would fail.
        boolean hasStarAnswers = responses > 0;
        List<Integer> distribution = hasStarAnswers
                ? List.of(counts.oneStar(), counts.twoStars(), counts.threeStars(),
                        counts.fourStars(), counts.fiveStars())
                : List.of();
        BigDecimal satisfaction = hasStarAnswers
                ? percent(counts.fourStars() + counts.fiveStars(), responses)
                : null;
        BigDecimal detractors = hasStarAnswers
                ? percent(counts.oneStar() + counts.twoStars(), responses)
                : null;

        ParticipationKpi participation = buildParticipation(counts.eligibleStudents(), counts.submissions());
        NpsKpi nps = buildNps(npsCounts, minResponses);

        return new CsatKpiResult(KpiStatus.AVAILABLE, responses, counts.abstentions(), distribution,
                satisfaction, detractors, SATISFACTION_TARGET, DETRACTORS_TARGET,
                participation, nps, TARGETS);
    }

    /**
     * Builds participation metrics.
     *
     * @param eligible total eligible students
     * @param submissions total submissions
     * @return participation metrics or null if both are null
     */
    private static ParticipationKpi buildParticipation(Integer eligible, Integer submissions) {
        if (eligible == null && submissions == null) {
            return null;
        }
        BigDecimal rate = (eligible != null && eligible > 0 && submissions != null)
                ? percent(submissions, eligible)
                : null;
        return new ParticipationKpi(eligible, submissions, rate);
    }

    /**
     * Builds Net Promoter Score metrics from raw counts.
     *
     * @param counts raw NPS counts
     * @param minResponses minimum answers to show values (PAR-18)
     * @return NPS metrics, or null when there are no counts or too few answers to keep them anonymous
     */
    private static NpsKpi buildNps(NpsCounts counts, int minResponses) {
        if (counts == null || counts.responses() < minResponses) {
            return null;
        }
        int responses = counts.responses();
        Map<String, Long> distribution = npsDistribution(counts);
        if (responses == 0) {
            return new NpsKpi(null, null, null, null, 0, distribution);
        }
        int promoters = counts.promoters();
        int passives = counts.passives();
        int detractors = counts.detractors();

        BigDecimal promotersPct = percent(promoters, responses);
        BigDecimal passivesPct = percent(passives, responses);
        BigDecimal detractorsPct = percent(detractors, responses);

        BigDecimal score = BigDecimal.valueOf(promoters - detractors)
                .multiply(ONE_HUNDRED)
                .divide(BigDecimal.valueOf(responses), PERCENT_SCALE, RoundingMode.HALF_UP);

        return new NpsKpi(score, promotersPct, passivesPct, detractorsPct, responses, distribution);
    }

    private static Map<String, Long> npsDistribution(NpsCounts counts) {
        Map<String, Long> map = new LinkedHashMap<>();
        map.put("1", (long) counts.score1());
        map.put("2", (long) counts.score2());
        map.put("3", (long) counts.score3());
        map.put("4", (long) counts.score4());
        map.put("5", (long) counts.score5());
        map.put("6", (long) counts.score6());
        map.put("7", (long) counts.score7());
        map.put("8", (long) counts.score8());
        map.put("9", (long) counts.score9());
        map.put("10", (long) counts.score10());
        return map;
    }

    /**
     * Builds KPIs with hidden values: only status, answers count and submissions (if present) remain.
     * All rates, distributions and NPS are null/empty.
     *
     * @param status why the values are hidden
     * @param responses emitted answers
     * @param submissions submissions count, kept if known (§7.3)
     * @return the hidden KPIs
     */
    private static CsatKpiResult hidden(KpiStatus status, int responses, Integer submissions) {
        ParticipationKpi participation = submissions != null
                ? new ParticipationKpi(null, submissions, null)
                : null;
        return new CsatKpiResult(status, responses, null, List.of(), null, null,
                SATISFACTION_TARGET, DETRACTORS_TARGET, participation, null, TARGETS);
    }

    /**
     * Share of a count over the denominator, rounded half up to one decimal.
     *
     * @param count answers or submissions in the group
     * @param total total emitted responses or eligible students, greater than zero
     * @return the percentage
     */
    private static BigDecimal percent(int count, int total) {
        return BigDecimal.valueOf(count).multiply(ONE_HUNDRED)
                .divide(BigDecimal.valueOf(total), PERCENT_SCALE, RoundingMode.HALF_UP);
    }
}
