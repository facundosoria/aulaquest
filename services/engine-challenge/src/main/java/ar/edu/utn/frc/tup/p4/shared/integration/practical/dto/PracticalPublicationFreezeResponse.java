package ar.edu.utn.frc.tup.p4.shared.integration.practical.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import java.util.UUID;

/**
 * Tema 05 publication freeze answer. Refusals carry no publication.
 *
 * @param status FROZEN, REPLAYED, CONFLICT, REJECTED or DISABLED
 * @param publication frozen publication, present only for FROZEN and REPLAYED
 * @param diagnostics reasons, empty when none
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PracticalPublicationFreezeResponse(
        @JsonProperty("status")
        String status,

        @JsonProperty("publication")
        Publication publication,

        @JsonProperty("diagnostics")
        List<Diagnostic> diagnostics) {

    /**
     * What Tema 05 froze. Fields Motor does not persist (canonical composition hash, runtime digests,
     * creation time) are ignored on purpose.
     *
     * @param publicationId publication identity
     * @param publicationRevision revision over everything frozen
     * @param challengeId challenge the publication belongs to
     * @param draftRevision Motor digest echoed back
     * @param mainSha main commit
     * @param testsSha tests commit, the zero sha when the branch is absent
     * @param ledgerVersionId finalized ledger version
     * @param compositionSha256 raw composition hash
     * @param evaluationSha256 private evaluation hash
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    @SuppressWarnings("PMD.CommentSize")
    public record Publication(
            @JsonProperty("publication_id")
            String publicationId,

            @JsonProperty("publication_revision")
            String publicationRevision,

            @JsonProperty("challenge_id")
            UUID challengeId,

            @JsonProperty("draft_revision")
            String draftRevision,

            @JsonProperty("main_sha")
            String mainSha,

            @JsonProperty("tests_sha")
            String testsSha,

            @JsonProperty("ledger_version_id")
            UUID ledgerVersionId,

            @JsonProperty("composition_sha256")
            String compositionSha256,

            @JsonProperty("evaluation_sha256")
            String evaluationSha256) {
    }

    /**
     * One reason for a refusal.
     *
     * @param code stable reason code
     * @param componentId component the reason refers to, when any
     * @param message human-readable detail
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Diagnostic(
            @JsonProperty("code")
            String code,

            @JsonProperty("component_id")
            String componentId,

            @JsonProperty("message")
            String message) {
    }
}
