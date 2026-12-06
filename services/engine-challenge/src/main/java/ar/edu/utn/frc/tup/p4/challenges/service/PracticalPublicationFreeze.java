package ar.edu.utn.frc.tup.p4.challenges.service;

import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.PublicationFreezeResponse;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Entry point of the practical publication freeze: checks that the caller owns the challenge, then runs the
 * three-phase freeze. It is deliberately not transactional, because the peer call must hold no lock.
 */
@SuppressWarnings("PMD.CommentSize")
@Service
@RequiredArgsConstructor
public class PracticalPublicationFreeze {

    /** Ownership lookup. */
    private final ChallengeAccess access;
    /** Three-phase freeze. */
    private final PublicationFreezeOrchestrator orchestrator;

    /** Freezes the current practical draft for its owner, idempotently by operation.
     * @param challengeId challenge being published
     * @param operationId idempotency key
     * @param editor authenticated owner or admin
     * @return freeze outcome
     */
    public PublicationFreezeResponse freeze(UUID challengeId, UUID operationId, CurrentUser editor) {
        access.writable(challengeId, editor);
        PublicationFreezeOrchestrator.Result result = orchestrator.freeze(
                challengeId, operationId, editor.id(), editor.organizationId());
        return new PublicationFreezeResponse(result.status().name(), result.publicationId(), result.revision(),
                result.diagnostics());
    }
}
