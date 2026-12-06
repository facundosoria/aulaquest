package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Private authoring state and the current challenge snapshot for confirmation.
 * @param state UNCONFIGURED, READY or REQUIRES_REVIEW
 * @param templateCommitSha current template version
 * @param statementHash current statement fingerprint
 * @param revision latest private revision, null when unconfigured
 */
public record ReferenceSolutionResponse(@JsonProperty("state") String state,
        @JsonProperty("template_commit_sha") String templateCommitSha, @JsonProperty("statement_hash") String statementHash,
        @JsonProperty("revision") ReferenceSolutionRevisionResponse revision) {
    /** {@inheritDoc} */
    @Override
    public String toString() {
        return "ReferenceSolutionResponse[state=" + state + ", revision=[REDACTED]]";
    }
}
