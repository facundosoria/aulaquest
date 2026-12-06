package ar.edu.utn.frc.tup.p4.vpcr.dtos.review;

import ar.edu.utn.frc.tup.p4.vpcr.services.ReviewChallengeValidationProblem;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.UUID;

/** Authoring projection returned to a professor instead of a JPA entity.
 * @param title challenge title
 * @param statement challenge statement
 * @param language programming language
 * @param pullRequest pull-request metadata
 * @param conventions review conventions
 * @param files source files
 * @param contentVersionId content version identifier
 * @param versionNumber content version number
 * @param lockVersion optimistic-concurrency version
 * @param status content status
 * @param contentHash ready content hash
 * @param diffHash identity of the complete structured diff
 * @param problems validation problems
 * @param warnings validation warnings
 * @param expectedFindings private expected findings
 */
@SuppressWarnings("PMD.CommentSize")
public record ReviewChallengeAuthoringResponse(
        String title,
        String statement,
        String language,
        @JsonProperty("pull_request") ReviewChallengeRequest.PullRequest pullRequest,
        List<String> conventions,
        List<ReviewChallengeRequest.FileInput> files,
        @JsonProperty("content_version_id") UUID contentVersionId,
        @JsonProperty("version_number") Integer versionNumber,
        @JsonProperty("lock_version") Long lockVersion,
        String status,
        @JsonProperty("content_hash") String contentHash,
        @JsonProperty("diff_hash")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String diffHash,
        List<ReviewChallengeValidationProblem> problems,
        List<ReviewChallengeValidationProblem> warnings,
        @JsonProperty("expected_findings") List<ReviewExpectedFindingResponse> expectedFindings) {

    /** Creates an immutable response projection. */
    public ReviewChallengeAuthoringResponse {
        conventions = List.copyOf(conventions);
        files = List.copyOf(files);
        problems = List.copyOf(problems);
        warnings = List.copyOf(warnings);
        expectedFindings = List.copyOf(expectedFindings);
    }
}
