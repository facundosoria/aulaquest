package ar.edu.utn.frc.tup.p4.repositories;

/**
 * Purchases of one chest by one student, read grouped by chest by
 * {@link OrderRepository#countChestPurchasesSince} and
 * {@link OrderRepository#countChestPurchasesEver} (US-12004 T03 /
 * Task #12018).
 */
public interface ChestPurchaseCountView {

    /**
     * Chest the grouped orders bought.
     *
     * @return chest identifier
     */
    Long getChestId();

    /**
     * Number of orders of the student for that chest.
     *
     * @return number of purchases, at least 1
     */
    Long getPurchases();
}
