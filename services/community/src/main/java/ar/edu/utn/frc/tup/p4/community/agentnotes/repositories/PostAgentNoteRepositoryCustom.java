package ar.edu.utn.frc.tup.p4.community.agentnotes.repositories;

import ar.edu.utn.frc.tup.p4.community.agentnotes.entities.PostAgentNoteEntity;

/**
 * Custom repository contract for direct agent note database operations.
 */
@SuppressWarnings("PMD.CommentSize")
public interface PostAgentNoteRepositoryCustom {

    /**
     * Inserts a pending note unless its message already has one. The check and the insert are a
     * single statement, so a concurrent request waits for the other one instead of violating
     * {@code uq_agent_notes_one_pending} and aborting the transaction of the message.
     *
     * @param note pending note to insert
     * @return true when the note was inserted, false when the message already had a pending note
     */
    boolean insertPendingIfAbsent(PostAgentNoteEntity note);

    /**
     * Inserts the LIMITED note of a user that hit the rate limit unless the message already has
     * one. A single statement on {@code uq_agent_notes_one_rate_limited}, for the same reason as
     * {@link #insertPendingIfAbsent}.
     *
     * @param note LIMITED note flagged as rate limited
     * @return true when the note was inserted, false when the message already had one
     */
    boolean insertRateLimitedIfAbsent(PostAgentNoteEntity note);
}
