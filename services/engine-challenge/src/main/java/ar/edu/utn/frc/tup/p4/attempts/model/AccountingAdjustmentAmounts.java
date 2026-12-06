package ar.edu.utn.frc.tup.p4.attempts.model;

import java.math.BigDecimal;

/** Financial movements and resulting balance reported together by Accounting.
 * @param coinsDelta signed coins moved
 * @param coinsTotal total coins after the adjustment
 * @param lifeDelta signed lives moved, absent before Accounting stage two
 */
public record AccountingAdjustmentAmounts(BigDecimal coinsDelta, BigDecimal coinsTotal, Integer lifeDelta) {
}
