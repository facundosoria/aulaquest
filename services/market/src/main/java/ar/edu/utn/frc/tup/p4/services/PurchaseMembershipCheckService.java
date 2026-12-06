package ar.edu.utn.frc.tup.p4.services;

/**
 * Service for off-thread cohort membership revalidation and confirmation or
 * rollback of orders at {@code ITEM_PROVISIONED} (Task #14242, GitHub #358
 * point 3.3).
 *
 * <p>Moves remote HTTP calls to Cursos off the {@code accounting.events} Kafka
 * listener thread while preserving the rule that {@code HOLD_CONFIRM_REQUESTED}
 * is never issued if the membership is no longer valid (US-8403).</p>
 */
public interface PurchaseMembershipCheckService {

    /**
     * Checks deadline and membership for a single order at
     * {@code ITEM_PROVISIONED} and decides whether to confirm or roll back the
     * purchase.
     *
     * @param orderId persisted order identifier
     */
    void checkAndConfirm(Long orderId);

    /**
     * Sweeps a keyset-paged batch of orders with
     * {@code membershipCheckPending = true} and processes each one. Acts as a
     * safety net for missed after-commit triggers.
     */
    void processPending();
}
