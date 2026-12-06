package ar.edu.utn.frc.tup.p4.challenges.integration;

import ar.edu.utn.frc.tup.p4.challenges.model.FreezeAnswer;
import ar.edu.utn.frc.tup.p4.challenges.model.FreezeRequest;

/**
 * Asks the practical peer to freeze a publication. Called with no transaction and no lock held.
 * An implementation reports an unreachable or incoherent peer as {@link FreezeAnswer#unavailable} and
 * must be idempotent by {@link FreezeRequest#operationId()}.
 */
@SuppressWarnings("PMD.CommentSize")
public interface PracticalFreezePort {

    /** Freezes the publication, or reports why it could not.
     * @param request freeze request
     * @return peer answer, never null
     */
    FreezeAnswer freeze(FreezeRequest request);
}
