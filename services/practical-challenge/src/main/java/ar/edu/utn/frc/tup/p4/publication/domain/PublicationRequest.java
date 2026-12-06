package ar.edu.utn.frc.tup.p4.publication.domain;

import java.util.UUID;

/**
 * What an activation asks Practical to freeze: the stable expected revision. The Practical refs and the
 * composition hashes are part of it, so a draft-hash-only freeze cannot race a template save.
 * @param challengeId the challenge being published
 * @param operationId idempotency key of the activation attempt
 * @param draftRevision opaque revision of the academic definition, owned by the caller and never interpreted
 * @param mainSha expected commit of {@code main}
 * @param testsSha expected commit of {@code tests}, the zero sha when the branch is absent
 * @param ledgerVersionId finalized ledger version the refs belong to
 * @param compositionSha256 expected raw hash of {@code .tpi/composition.json}
 * @param compositionCanonicalSha256 expected canonical hash of the same file
 * @param evaluationSha256 expected hash of the private evaluation, the grading source
 */
@SuppressWarnings("PMD.CommentSize")
public record PublicationRequest(String challengeId, String operationId, String draftRevision, String mainSha,
        String testsSha, UUID ledgerVersionId, String compositionSha256, String compositionCanonicalSha256,
        String evaluationSha256) {
}
