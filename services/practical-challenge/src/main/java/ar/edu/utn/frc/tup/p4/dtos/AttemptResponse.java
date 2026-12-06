package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * Attempt summary for listing.
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class AttemptResponse {

    /**
     * The attempt id.
     */
    private String id;

    /**
     * The id of the practical challenge attempted.
     */
    @JsonProperty("practical_challenge_id")
    private String practicalChallengeId;

    /**
     * The title of the challenge attempted.
     */
    @JsonProperty("challenge_title")
    private String challengeTitle;

    /**
     * The attempt creation date and time.
     */
    @JsonProperty("creation_datetime")
    private Instant creationDatetime;

    /**
     * The attempt status ({@code STARTED} or {@code SUBMITTED}).
     */
    private String status;

    /**
     * The commit sha of the challenge template this service actually
     * resolved the student repository from, i.e. the challenge's own
     * {@code versionCommitSha} at read time. Returned alongside
     * {@link #requestedCourseId}/{@link #requestedTemplateCommitSha} so the
     * caller can compare them and detect drift on its own side; it is not a
     * per-attempt frozen pin (see {@code docs/app_doc/git-workspace.md}).
     */
    @JsonProperty("version_commit_sha")
    private String versionCommitSha;

    /**
     * The course id the caller requested when opening this attempt, if any.
     * Pure traceability, see {@code AttemptCreateRequest#getCourseId()}.
     */
    @JsonProperty("requested_course_id")
    private String requestedCourseId;

    /**
     * The template commit sha the caller requested when opening this
     * attempt, if any. Pure traceability, see
     * {@code AttemptCreateRequest#getTemplateCommitSha()}.
     */
    @JsonProperty("requested_template_commit_sha")
    private String requestedTemplateCommitSha;

    /**
     * The row id of the variant the attempt was drawn to; equals
     * {@link #practicalChallengeId} when the challenge has no pool.
     */
    @JsonProperty("variant_id")
    private String variantId;
}
