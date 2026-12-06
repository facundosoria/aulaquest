package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.experimental.Accessors;
import java.time.Instant;
import java.util.UUID;

/** Private immutable projection returned only to its authorized author. */
@Getter
@Accessors(fluent = true)
@AllArgsConstructor
public final class ReferenceSolutionRevisionResponse {
    /** Immutable revision identifier. */
    @JsonProperty("revision_id")
    private final UUID revisionId;
    /** Confirmation sequence. */
    @JsonProperty("revision_number")
    private final int revisionNumber;
    /** Private reference text. */
    @JsonProperty("content")
    private final String content;
    /** Fingerprint of the exact reference. */
    @JsonProperty("content_hash")
    private final String contentHash;
    /** Confirmed template version. */
    @JsonProperty("template_commit_sha")
    private final String templateCommitSha;
    /** Confirmed statement fingerprint. */
    @JsonProperty("statement_hash")
    private final String statementHash;
    /** Authenticated challenge creator. */
    @JsonProperty("created_by")
    private final String createdBy;
    /** Server confirmation time. */
    @JsonProperty("created_at")
    private final Instant createdAt;
    /** {@inheritDoc} */
    @Override
    public String toString() {
        return "ReferenceSolutionRevisionResponse[content=[REDACTED]]";
    }
}
