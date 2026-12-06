package ar.edu.utn.frc.tup.p4.publication.domain;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

/**
 * Immutable freeze of a challenge at activation: the canonical refs, the composition hashes, the grading
 * source and the effective components. {@link #revision()} identifies it and does not depend on the
 * operation that produced it.
 * @param challengeId the published challenge
 * @param draftRevision opaque revision of the academic definition
 * @param mainSha frozen commit of {@code main}
 * @param testsSha frozen commit of {@code tests}, the zero sha when absent
 * @param ledgerVersionId finalized ledger version
 * @param compositionSha256 raw composition hash
 * @param compositionCanonicalSha256 canonical composition hash
 * @param evaluationSha256 grading source hash
 * @param components frozen components, ordered by id
 * @param revision SHA-256 over every field above
 * @param compositionJson the exact composition text whose raw hash is {@code compositionSha256}; it is covered by
 *        the revision through that hash and is null only for a publication stored before it was kept
 * @param declaredComponents the component ids the private evaluation declared at {@code testsSha} (its
 *        {@code components} ids and {@code selected_components}); derived from the evaluation the
 *        {@code evaluationSha256} covers, so it is not part of the revision. Null for a publication stored before it
 *        was kept or whose evaluation could not be read, which means "unknown", never "none"
 */
@SuppressWarnings("PMD.CommentSize")
public record PublicationSnapshot(String challengeId, String draftRevision, String mainSha, String testsSha,
        UUID ledgerVersionId, String compositionSha256, String compositionCanonicalSha256, String evaluationSha256,
        List<FrozenComponent> components, String revision, String compositionJson, List<String> declaredComponents) {

    /** Copies the component list and the declared ids. */
    @SuppressWarnings({"PMD.UnusedAssignment", "PMD.NullAssignment"}) // Compact record parameters initialize fields.
    public PublicationSnapshot {
        components = components == null ? List.of() : List.copyOf(components);
        declaredComponents = declaredComponents == null ? null : List.copyOf(declaredComponents);
    }

    /**
     * Creates a snapshot that does not carry the declared component ids.
     * @param challengeId the published challenge
     * @param draftRevision opaque revision of the academic definition
     * @param mainSha frozen commit of {@code main}
     * @param testsSha frozen commit of {@code tests}
     * @param ledgerVersionId finalized ledger version
     * @param compositionSha256 raw composition hash
     * @param compositionCanonicalSha256 canonical composition hash
     * @param evaluationSha256 grading source hash
     * @param components frozen components
     * @param revision SHA-256 over every field above
     * @param compositionJson the frozen composition text
     */
    @SuppressWarnings("PMD.ExcessiveParameterList")
    public PublicationSnapshot(String challengeId, String draftRevision, String mainSha, String testsSha,
            UUID ledgerVersionId, String compositionSha256, String compositionCanonicalSha256, String evaluationSha256,
            List<FrozenComponent> components, String revision, String compositionJson) {
        this(challengeId, draftRevision, mainSha, testsSha, ledgerVersionId, compositionSha256,
                compositionCanonicalSha256, evaluationSha256, components, revision, compositionJson, null);
    }

    /**
     * Creates a snapshot that does not carry the frozen composition text.
     * @param challengeId the published challenge
     * @param draftRevision opaque revision of the academic definition
     * @param mainSha frozen commit of {@code main}
     * @param testsSha frozen commit of {@code tests}
     * @param ledgerVersionId finalized ledger version
     * @param compositionSha256 raw composition hash
     * @param compositionCanonicalSha256 canonical composition hash
     * @param evaluationSha256 grading source hash
     * @param components frozen components
     * @param revision SHA-256 over every field above
     */
    @SuppressWarnings("PMD.ExcessiveParameterList")
    public PublicationSnapshot(String challengeId, String draftRevision, String mainSha, String testsSha,
            UUID ledgerVersionId, String compositionSha256, String compositionCanonicalSha256, String evaluationSha256,
            List<FrozenComponent> components, String revision) {
        this(challengeId, draftRevision, mainSha, testsSha, ledgerVersionId, compositionSha256,
                compositionCanonicalSha256, evaluationSha256, components, revision, null);
    }

    /**
     * The stable, immutable identity of this frozen revision: the name-based UUID (version 3, RFC 4122) of the
     * UTF-8 bytes {@code <challenge_id>:<publication_revision>}, hashed with MD5 and no namespace prefix, exactly
     * {@link UUID#nameUUIDFromBytes(byte[])}. It depends only on columns that are never updated, so every replay,
     * every read back and every attempt pinned to it names the same value, and another revision of the same
     * challenge would name another one.
     * @return the publication id
     */
    public UUID publicationId() {
        return UUID.nameUUIDFromBytes((challengeId + ":" + revision).getBytes(StandardCharsets.UTF_8));
    }
}
