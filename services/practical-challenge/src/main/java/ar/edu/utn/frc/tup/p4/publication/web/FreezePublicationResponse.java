package ar.edu.utn.frc.tup.p4.publication.web;

import ar.edu.utn.frc.tup.p4.publication.application.PublicationFreezeService.Answer;
import ar.edu.utn.frc.tup.p4.publication.application.PublicationStore.StoredPublication;
import ar.edu.utn.frc.tup.p4.publication.domain.PublicationDiagnostic;
import ar.edu.utn.frc.tup.p4.publication.domain.PublicationSnapshot;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.List;

/**
 * Answer of a freeze: what happened, the frozen identity when there is one, and the reasons otherwise.
 * @param status {@code FROZEN}, {@code REPLAYED}, {@code REJECTED}, {@code CONFLICT} or {@code DISABLED}
 * @param publication the frozen identity, absent unless frozen or replayed
 * @param diagnostics the reasons for a refusal, empty otherwise
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@SuppressWarnings("PMD.CommentSize")
public record FreezePublicationResponse(
        @JsonProperty("status") String status,
        @JsonProperty("publication") PublicationView publication,
        @JsonProperty("diagnostics") List<DiagnosticView> diagnostics) {

    /**
     * Maps a service answer to the wire shape.
     * @param answer the answer
     * @return the response
     */
    public static FreezePublicationResponse of(Answer answer) {
        return new FreezePublicationResponse(answer.outcome().name(),
                answer.publication() == null ? null : view(answer.publication()),
                answer.diagnostics().stream().map(FreezePublicationResponse::diagnostic).toList());
    }

    private static PublicationView view(StoredPublication stored) {
        PublicationSnapshot snapshot = stored.snapshot();
        return new PublicationView(snapshot.publicationId().toString(), snapshot.revision(), snapshot.challengeId(),
                snapshot.draftRevision(), snapshot.mainSha(), snapshot.testsSha(),
                snapshot.ledgerVersionId() == null ? null : snapshot.ledgerVersionId().toString(),
                snapshot.compositionSha256(), snapshot.compositionCanonicalSha256(), snapshot.evaluationSha256(),
                snapshot.components().stream().map(component -> new RuntimeDigestView(component.id(),
                        component.runtimeRef(), component.runtimeDigest())).toList(), stored.createdAt());
    }

    private static DiagnosticView diagnostic(PublicationDiagnostic item) {
        return new DiagnosticView(item.code(), item.componentId(), item.message());
    }

    /**
     * The frozen identity.
     * @param publicationId stable identity derived from the challenge and the revision, the same on every replay
     * @param publicationRevision SHA-256 over everything frozen; independent of the operation that produced it
     * @param challengeId the published challenge
     * @param draftRevision the opaque revision the caller froze
     * @param mainSha frozen commit of {@code main}
     * @param testsSha frozen commit of {@code tests}, the zero sha when absent
     * @param ledgerVersionId finalized ledger version
     * @param compositionSha256 raw hash of the composition file
     * @param compositionCanonicalSha256 canonical hash of the composition file
     * @param evaluationSha256 hash of the private evaluation, the grading source
     * @param runtimeDigests verified digest of the runtime of each component
     * @param createdAt when it was stored
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @SuppressWarnings("PMD.ExcessiveParameterList")
    public record PublicationView(
            @JsonProperty("publication_id") String publicationId,
            @JsonProperty("publication_revision") String publicationRevision,
            @JsonProperty("challenge_id") String challengeId,
            @JsonProperty("draft_revision") String draftRevision,
            @JsonProperty("main_sha") String mainSha,
            @JsonProperty("tests_sha") String testsSha,
            @JsonProperty("ledger_version_id") String ledgerVersionId,
            @JsonProperty("composition_sha256") String compositionSha256,
            @JsonProperty("composition_canonical_sha256") String compositionCanonicalSha256,
            @JsonProperty("evaluation_sha256") String evaluationSha256,
            @JsonProperty("runtime_digests") List<RuntimeDigestView> runtimeDigests,
            @JsonProperty("created_at") Instant createdAt) {
    }

    /**
     * Verified runtime of one component.
     * @param componentId the component
     * @param runtimeRef the approved runtime it names
     * @param runtimeDigest the verified digest of that runtime, prefixed with {@code sha256:}
     */
    public record RuntimeDigestView(
            @JsonProperty("component_id") String componentId,
            @JsonProperty("runtime_ref") String runtimeRef,
            @JsonProperty("runtime_digest") String runtimeDigest) {
    }

    /**
     * One reason a freeze was refused.
     * @param code stable machine code
     * @param componentId the component it concerns, absent when it concerns the publication
     * @param message safe human readable text
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DiagnosticView(
            @JsonProperty("code") String code,
            @JsonProperty("component_id") String componentId,
            @JsonProperty("message") String message) {
    }
}
