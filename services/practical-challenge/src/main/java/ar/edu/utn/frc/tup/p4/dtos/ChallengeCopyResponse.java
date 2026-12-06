package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * The repository a practical challenge copy produced and the provenance of
 * its content.
 *
 * @param challengeId the destination challenge the repository belongs to
 * @param repoUrl the new repository created for the destination
 * @param sourceRepo the repository the content was copied from
 * @param sourceCommit the immutable source commit the content was copied at
 */
@SuppressWarnings("PMD.CommentSize")
public record ChallengeCopyResponse(
        @JsonProperty("challenge_id") String challengeId,
        @JsonProperty("repo_url") String repoUrl,
        @JsonProperty("source_repo") String sourceRepo,
        @JsonProperty("source_commit") String sourceCommit) {
}
