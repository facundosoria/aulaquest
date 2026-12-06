package ar.edu.utn.frc.tup.p4.reporting.services.kpi;

import java.math.BigDecimal;

/**
 * Reference targets for survey satisfaction and detractor metrics.
 *
 * @param satisfiedPercent reference satisfaction target percentage
 * @param detractorPercent reference detractors target percentage
 */
public record CsatTargets(BigDecimal satisfiedPercent, BigDecimal detractorPercent) {

    /** Default satisfaction target (80%). */
    public static final BigDecimal DEFAULT_SATISFACTION_TARGET = BigDecimal.valueOf(80);

    /** Default detractors target (10%). */
    public static final BigDecimal DEFAULT_DETRACTORS_TARGET = BigDecimal.TEN;

    /**
     * Creates default targets (80% satisfaction, 10% detractors).
     *
     * @return default targets
     */
    public static CsatTargets defaults() {
        return new CsatTargets(DEFAULT_SATISFACTION_TARGET, DEFAULT_DETRACTORS_TARGET);
    }
}
