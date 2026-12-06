package ar.edu.utn.frc.tup.p4.engine.runner;

import lombok.Builder;
import lombok.Value;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * Aggregate metrics of a runner call, derived from its per-case
 * results so they always stay consistent with them. A metric nobody measured
 * is {@code null}, never zero.
 */
@Value
@Builder
public class RunnerMetrics {

    /**
     * Decimal places kept in the averaged metrics.
     */
    private static final int SCALE = 2;

    /**
     * Average execution time across the cases that reported one, in
     * milliseconds; {@code null} if no case did.
     */
    private final BigDecimal avgExecutionTimeMs;

    /**
     * Average peak memory across the cases that measured it, in kilobytes;
     * {@code null} if none did (the sandbox does not report memory).
     */
    private final BigDecimal avgRamKb;

    /**
     * How many cases timed out.
     */
    private final int timedOutCount;

    /**
     * Derives the aggregate metrics from a runner's per-case results.
     * @param cases the per-case results of the run
     * @return the resulting metrics; an average with nothing measured is null
     */
    public static RunnerMetrics from(List<CaseResult> cases) {
        long timedOutCount = cases.stream().filter(CaseResult::isTimedOut).count();
        return RunnerMetrics.builder()
                .avgExecutionTimeMs(average(cases, caseResult -> caseResult.isTimeUnknown()
                        ? null : BigDecimal.valueOf(caseResult.getExecutionTimeMs())))
                .avgRamKb(average(cases, caseResult -> caseResult.getRamKb() == null
                        ? null : BigDecimal.valueOf(caseResult.getRamKb())))
                .timedOutCount((int) timedOutCount)
                .build();
    }

    private static BigDecimal average(List<CaseResult> cases, Function<CaseResult, BigDecimal> measure) {
        List<BigDecimal> values = cases.stream().map(measure).filter(Objects::nonNull).toList();
        if (values.isEmpty()) {
            return null;
        }
        BigDecimal total = values.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        return total.divide(BigDecimal.valueOf(values.size()), SCALE, RoundingMode.HALF_UP);
    }
}
