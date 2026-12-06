package ar.edu.utn.frc.tup.p4.services;

/**
 * Service orchestrating the recovery of collective goals upon application startup
 * and during periodic scheduled closure ticks (US-9475 T05, Taiga task #9545).
 *
 * <p>Recovers:</p>
 * <ul>
 *   <li>SETTLING and FORFEITING goals whose collective confirm command left
 *       the outbox without reply past the retry timeout.</li>
 *   <li>FAILED and CANCELLED goals with contributions still HELD.</li>
 *   <li>FUNDED goals with CHARGED contributions whose reward item delivery
 *       has not been requested yet.</li>
 * </ul>
 */
public interface GoalRecoveryService {

    /**
     * Executes the recovery sweep across in-flight settlements, pending
     * hold releases, and unconfirmed reward items.
     */
    void recoverGoals();
}
