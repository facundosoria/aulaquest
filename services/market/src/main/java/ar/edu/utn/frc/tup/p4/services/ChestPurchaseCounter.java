package ar.edu.utn.frc.tup.p4.services;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.UUID;

/**
 * Counts the purchases of chests made by one student (US-12003 T02 /
 * Task #12013). The student view reads it to show the remaining quota, and
 * the purchase (US-12004) reads it to block a purchase without quota, so
 * both use the same count and the same period start. Implemented over the
 * chest orders by {@code OrderChestPurchaseCounter} (US-12004 T03 /
 * Task #12018).
 */
public interface ChestPurchaseCounter {

    /**
     * Counts the purchases of several chests by a student since the start of
     * the period, in one call, so the listing does not count chest by chest.
     *
     * @param organizationId organization of the chests
     * @param chestIds    ids of the chests, already loaded within their course
     * @param studentId   id of the student
     * @param periodStart inclusive start, in the zone of the application
     *                    clock; {@code null} counts every purchase
     * @return purchases per chest id, never negative; a chest without
     *         purchases may be absent
     */
    Map<Long, Long> countPurchases(UUID organizationId, Collection<Long> chestIds, String studentId,
                                    LocalDateTime periodStart);

    /**
     * Counts the purchases of one chest by a student since the start of the
     * period.
     *
     * @param organizationId organization of the chest
     * @param chestId     id of the chest, already loaded within its course
     * @param studentId   id of the student
     * @param periodStart inclusive start, in the zone of the application
     *                    clock; {@code null} counts every purchase
     * @return number of purchases, never negative
     */
    default long countPurchases(UUID organizationId, Long chestId, String studentId, LocalDateTime periodStart) {
        return countPurchases(organizationId, Collections.singletonList(chestId), studentId, periodStart)
                .getOrDefault(chestId, 0L);
    }
}
