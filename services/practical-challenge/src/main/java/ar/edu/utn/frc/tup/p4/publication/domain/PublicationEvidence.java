package ar.edu.utn.frc.tup.p4.publication.domain;

import java.util.List;
import java.util.UUID;

/**
 * What was actually observed at freeze time, from verified sources only. The freezer never reads anything
 * itself, so a missing item stays missing instead of being invented.
 * @param mainSha observed commit of {@code main}
 * @param testsSha observed commit of {@code tests}, the zero sha when absent
 * @param ledgerVersionId observed finalized ledger version, null when the ledger holds none
 * @param compositionSha256 raw hash computed from the observed composition file
 * @param compositionCanonicalSha256 canonical hash computed from the same file
 * @param evaluationSha256 hash of the private evaluation read at {@code tests}, null when there is none
 * @param publishable whether the composition validated as publishable
 * @param components the components of the observed composition
 * @param compositionJson the observed composition text the raw hash was computed from, null when not kept
 * @param declaredComponents ids the observed private evaluation declares (components and selected components), null
 *        when it could not be read or declares none
 */
@SuppressWarnings("PMD.CommentSize")
public record PublicationEvidence(String mainSha, String testsSha, UUID ledgerVersionId, String compositionSha256,
        String compositionCanonicalSha256, String evaluationSha256, boolean publishable,
        List<ComponentEvidence> components, String compositionJson, List<String> declaredComponents) {

    /** Copies the component list and the declared ids. */
    @SuppressWarnings({"PMD.UnusedAssignment", "PMD.NullAssignment"}) // Compact record parameters initialize fields.
    public PublicationEvidence {
        components = components == null ? List.of() : List.copyOf(components);
        declaredComponents = declaredComponents == null ? null : List.copyOf(declaredComponents);
    }

    /**
     * Creates evidence that does not carry the declared component ids.
     * @param mainSha observed commit of {@code main}
     * @param testsSha observed commit of {@code tests}
     * @param ledgerVersionId observed finalized ledger version
     * @param compositionSha256 raw hash of the observed composition file
     * @param compositionCanonicalSha256 canonical hash of the same file
     * @param evaluationSha256 hash of the private evaluation
     * @param publishable whether the composition validated as publishable
     * @param components the components of the observed composition
     * @param compositionJson the observed composition text
     */
    @SuppressWarnings("PMD.ExcessiveParameterList")
    public PublicationEvidence(String mainSha, String testsSha, UUID ledgerVersionId, String compositionSha256,
            String compositionCanonicalSha256, String evaluationSha256, boolean publishable,
            List<ComponentEvidence> components, String compositionJson) {
        this(mainSha, testsSha, ledgerVersionId, compositionSha256, compositionCanonicalSha256, evaluationSha256,
                publishable, components, compositionJson, null);
    }

    /**
     * Creates evidence that does not carry the composition text.
     * @param mainSha observed commit of {@code main}
     * @param testsSha observed commit of {@code tests}
     * @param ledgerVersionId observed finalized ledger version
     * @param compositionSha256 raw hash of the observed composition file
     * @param compositionCanonicalSha256 canonical hash of the same file
     * @param evaluationSha256 hash of the private evaluation
     * @param publishable whether the composition validated as publishable
     * @param components the components of the observed composition
     */
    @SuppressWarnings("PMD.ExcessiveParameterList")
    public PublicationEvidence(String mainSha, String testsSha, UUID ledgerVersionId, String compositionSha256,
            String compositionCanonicalSha256, String evaluationSha256, boolean publishable,
            List<ComponentEvidence> components) {
        this(mainSha, testsSha, ledgerVersionId, compositionSha256, compositionCanonicalSha256, evaluationSha256,
                publishable, components, null);
    }

    /**
     * Observed facts about one component.
     * @param id component id
     * @param technologyId catalog technology
     * @param runtimeRef approved runtime the composition names
     * @param function {@code BACKEND} or {@code FRONTEND}
     * @param root repository folder of the component
     * @param template immutable template it was scaffolded from, null when no verified source exists
     * @param runtimeDigest verified digest of the runtime, null when no verified source exists
     */
    public record ComponentEvidence(String id, String technologyId, String runtimeRef, String function, String root,
            TemplatePin template, String runtimeDigest) {
    }

    /**
     * Repository and full commit a template was pinned to.
     * @param repository the {@code owner/name} slug
     * @param commitSha the full 40-hex commit
     */
    public record TemplatePin(String repository, String commitSha) {
    }
}
