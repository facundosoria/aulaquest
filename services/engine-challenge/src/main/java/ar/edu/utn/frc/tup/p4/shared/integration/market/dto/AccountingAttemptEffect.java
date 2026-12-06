package ar.edu.utn.frc.tup.p4.shared.integration.market.dto;

/**
 * Economic effect attributable to an attempt across lives, coins and items.
 *
 * @param lives life effect block
 * @param coins coin effect block
 * @param items item effect block
 */
public record AccountingAttemptEffect(
        AccountingLivesEffect lives,
        AccountingCoinsEffect coins,
        AccountingItemsEffect items) {
}
