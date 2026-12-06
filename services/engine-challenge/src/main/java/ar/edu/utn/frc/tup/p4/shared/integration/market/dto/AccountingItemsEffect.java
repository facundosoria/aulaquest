package ar.edu.utn.frc.tup.p4.shared.integration.market.dto;

import java.util.List;

/**
 * Item effect block returned inside Accounting's economic outcome snapshot.
 *
 * @param status block status (CONFIRMED, PENDING, UNKNOWN)
 * @param entries item transition entries recorded by Accounting
 */
public record AccountingItemsEffect(
        String status,
        List<AccountingItemEntry> entries) {
}
