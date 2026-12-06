package ar.edu.utn.frc.tup.p4.challenges.service;

import ar.edu.utn.frc.tup.p4.challenges.integration.PracticalFreezePort;
import ar.edu.utn.frc.tup.p4.challenges.model.FreezeAnswer;
import ar.edu.utn.frc.tup.p4.challenges.model.FreezeRequest;
import ar.edu.utn.frc.tup.p4.challenges.model.PublicationJournal;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.PublicationRevisionStatus;
import ar.edu.utn.frc.tup.p4.shared.error.PublicationFreezeConflictException;
import ar.edu.utn.frc.tup.p4.shared.error.PublicationFreezeConflictException.Reason;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Three-phase practical publication freeze: a short transaction records the intent, the peer is
 * called with no transaction and no lock held, and a second short transaction confirms by
 * compare-and-set. It is deliberately not transactional itself. {@code PracticalPublicationController} exposes it.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class PublicationFreezeOrchestrator {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(PublicationFreezeOrchestrator.class);

    /** Activation settings. */
    private final PublicationRevisionProperties properties;
    /** The two short transactions. */
    private final PublicationFreezeTransactions transactions;
    /** Practical peer. */
    private final PracticalFreezePort peer;

    /**
     * Result of a freeze attempt.
     * @param status journal state; FROZEN_PENDING means the freeze is not confirmed
     * @param publicationId opaque publication identity, null unless CONFIRMED
     * @param revision opaque Practical revision, null unless CONFIRMED
     * @param diagnostics peer diagnostics, empty when none
     */
    public record Result(PublicationRevisionStatus status, String publicationId, String revision,
            List<String> diagnostics) {
    }

    /** Freezes the current practical draft with its owning organization.
     * @param challengeId challenge being published
     * @param operationId idempotency key
     * @param requestedBy editor asking for publication
     * @param organizationId organization owning the challenge
     * @return journal state after the attempt
     */
    public Result freeze(UUID challengeId, UUID operationId, UUID requestedBy, UUID organizationId) {
        if (!properties.enabled()) {
            throw new PublicationFreezeConflictException(Reason.DISABLED);
        }
        PublicationJournal begun = transactions.begin(challengeId, operationId);
        if (begun.status() != PublicationRevisionStatus.FROZEN_PENDING) {
            return result(begun, List.of());
        }
        // A joined row carries the operation already in flight for this digest; Tema 05 replays it.
        FreezeAnswer answer = ask(new FreezeRequest(challengeId, begun.operationId(), begun.draftRevision(),
                requestedBy, organizationId));
        return result(transactions.settle(begun.id(), answer),
                answer.diagnostics() == null ? List.of() : answer.diagnostics());
    }

    private FreezeAnswer ask(FreezeRequest request) {
        try {
            FreezeAnswer answer = peer.freeze(request);
            return answer == null ? FreezeAnswer.unavailable("The peer gave no answer") : answer;
        } catch (RuntimeException failure) {
            LOGGER.warn("PUBLICATION_FREEZE_PEER_FAILED challengeId={} operationId={} cause={}",
                    request.challengeId(), request.operationId(), failure.getClass().getSimpleName());
            return FreezeAnswer.unavailable("The peer could not be reached");
        }
    }

    private static Result result(PublicationJournal journal, List<String> diagnostics) {
        return new Result(journal.status(), journal.publicationId(), journal.revision(), diagnostics);
    }
}
