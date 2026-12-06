package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Motor's request to copy a practical challenge into another challenge. The
 * source revision is the immutable template version Motor saw, so the copy
 * never follows a moving branch.
 *
 * @param sourceChallengeId the challenge the content is copied from
 * @param destinationChallengeId the challenge the content is copied into
 * @param sourceRevision the immutable source template commit Motor reviewed
 * @param targetProfessorId the professor the copy is attributed to
 * @param destinationCourseCohortId optional UUID of the cohort the destination belongs to
 */
@SuppressWarnings("PMD.CommentSize")
public record ChallengeCopyRequest(
        @NotBlank @Size(max = ChallengeCopyRequest.CHALLENGE_ID_LENGTH)
        @JsonProperty("source_challenge_id") String sourceChallengeId,
        @NotBlank @Size(max = ChallengeCopyRequest.CHALLENGE_ID_LENGTH)
        @JsonProperty("destination_challenge_id") String destinationChallengeId,
        @NotBlank @Size(max = ChallengeCopyRequest.COMMIT_LENGTH)
        @JsonProperty("source_revision") String sourceRevision,
        @NotBlank @Size(max = ChallengeCopyRequest.PROFESSOR_ID_LENGTH)
        @JsonProperty("target_professor_id") String targetProfessorId,
        @Pattern(regexp = ChallengeCopyRequest.UUID_PATTERN, message = "must be a UUID")
        @JsonProperty("destination_course_cohort_id") String destinationCourseCohortId) {

    /** Canonical UUID text. */
    static final String UUID_PATTERN =
            "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}";

    /**
     * Request without a destination cohort.
     * @param source the source
     * @param destination the destination
     * @param revision the revision
     * @param professor the professor
     */
    public ChallengeCopyRequest(String source, String destination, String revision, String professor) {
        this(source, destination, revision, professor, null);
    }


    /** Maximum width of a challenge identifier. */
    static final int CHALLENGE_ID_LENGTH = 36;

    /** Maximum width of a commit revision. */
    static final int COMMIT_LENGTH = 64;

    /** Maximum width of a professor identifier. */
    static final int PROFESSOR_ID_LENGTH = 255;
}
