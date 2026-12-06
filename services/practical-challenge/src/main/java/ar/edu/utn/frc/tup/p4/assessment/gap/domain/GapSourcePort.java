package ar.edu.utn.frc.tup.p4.assessment.gap.domain;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Read-only access to the sessions and evidence events the gap module
 * inspects. Implementations never write to the session or evidence tables.
 */
public interface GapSourcePort {

    /**
     * Lists the sessions that are still active.
     *
     * @return their watch views, empty when there are none
     */
    List<SessionWatch> activeSessions();

    /**
     * Lists the client seqs stored for a session.
     *
     * @param sessionId session identifier
     * @return the seqs of the CLIENT stream in ascending order
     */
    List<Long> clientSeqs(UUID sessionId);

    /**
     * Reads the hash links of one stored client event.
     *
     * @param sessionId session identifier
     * @param seq client seq
     * @return its links, empty when no CLIENT event with that seq is stored
     */
    Optional<ChainLink> clientEventLink(UUID sessionId, long seq);

    /**
     * Reads the hash links of the stored client events inside a seq range.
     *
     * @param sessionId session identifier
     * @param range inclusive seq range
     * @return the links of the stored CLIENT events of the range, ascending by seq
     */
    List<StoredLink> clientLinks(UUID sessionId, SeqRange range);
}
