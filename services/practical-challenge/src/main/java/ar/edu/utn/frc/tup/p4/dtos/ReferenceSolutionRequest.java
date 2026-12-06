package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * Private confirmation with server-derived identity and content hash.
 * @param content private reference text
 * @param baseRevisionId revision edited by the teacher, null on first confirmation
 * @param templateCommitSha template version reviewed by the teacher
 * @param statementHash statement fingerprint reviewed by the teacher
 */
public record ReferenceSolutionRequest(@JsonProperty("content") String content,
        @JsonProperty("base_revision_id") UUID baseRevisionId,
        @JsonProperty("template_commit_sha") String templateCommitSha,
        @JsonProperty("statement_hash") String statementHash) {
    /** {@inheritDoc} */
    @Override
    public String toString() {
        return "ReferenceSolutionRequest[content=[REDACTED]]";
    }
}
