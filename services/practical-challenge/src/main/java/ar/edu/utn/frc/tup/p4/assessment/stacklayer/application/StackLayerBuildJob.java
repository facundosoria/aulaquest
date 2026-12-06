package ar.edu.utn.frc.tup.p4.assessment.stacklayer.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.Toolchain;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.List;

/**
 * A toolchain layer build a worker claimed: which template to warm the layers with and for which toolchains.
 *
 * @param challengeId the practical challenge
 * @param templateRepository the Git repository of the challenge's template
 * @param commitSha the exact template commit to build
 * @param aliases the toolchain aliases of the challenge, as the session stack hands them out
 * @param toolchains the configured aliases and digest-pinned images in the same order
 * @param claimToken the token the worker sends back to complete or fail the build
 * @param leaseUntil until when the worker holds the build
 */
@SuppressWarnings("PMD.CommentSize")
public record StackLayerBuildJob(@JsonProperty("challenge_id") String challengeId,
        @JsonProperty("template_repository") String templateRepository,
        @JsonProperty("commit_sha") String commitSha,
        @JsonProperty("aliases") List<String> aliases,
        @JsonProperty("toolchains") List<Toolchain> toolchains,
        @JsonProperty("claim_token") String claimToken,
        @JsonProperty("lease_until") Instant leaseUntil) {
}
