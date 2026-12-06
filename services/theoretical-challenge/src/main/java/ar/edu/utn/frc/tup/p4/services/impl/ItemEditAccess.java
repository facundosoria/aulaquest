package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.services.ChallengeLifecycleService;
import ar.edu.utn.frc.tup.p4.services.ContentAccessGuard;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Who may edit or simulate the edit of a question.
 *
 * <p>A bank question belongs to its course ({@link BankItemAccess}). A quiz copy follows the course of every quiz
 * that uses it: whoever writes in that course edits it even if another teacher made the copy, and a challenge
 * already deactivated changes nothing. A copy no quiz uses any more falls back to its author (a copy has no
 * course). Anyone else gets the 404 of a missing question.</p>
 */
@Component
@RequiredArgsConstructor
public class ItemEditAccess {

    /** Quizzes that use a copy. */
    private final ContentRepository contents;

    /** Course rules over a quiz. */
    private final ContentAccessGuard contentAccess;

    /** The challenge must still be active. */
    private final ChallengeLifecycleService lifecycle;

    /** Who may change a bank question: its course, or its author when it has none. */
    private final BankItemAccess bankAccess;

    /**
     * Rejects the caller unless they may edit the question. Locks the challenge, so it needs a writable transaction.
     *
     * @param item   the question
     * @param userId the caller
     */
    public void requireEditable(final ItemEntity item, final String userId) {
        require(item, userId, lifecycle::requireActive);
    }

    /**
     * Same rules to simulate the edit, without locking the challenge: the simulation writes nothing and runs in a
     * read-only transaction.
     *
     * @param item   the question
     * @param userId the caller
     */
    public void requireSimulable(final ItemEntity item, final String userId) {
        require(item, userId, lifecycle::requireNotDeactivated);
    }

    private void require(final ItemEntity item, final String userId, final Consumer<Collection<UUID>> challengeCheck) {
        final List<UUID> quizzes = item.isCopy() ? contents.findActiveIdsUsingItem(item.getId()) : List.of();
        if (quizzes.isEmpty()) {
            bankAccess.requireWritable(item, userId);
            return;
        }
        challengeCheck.accept(contentAccess.challengesWrittenBy(quizzes, userId));
    }
}
