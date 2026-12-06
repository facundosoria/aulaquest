package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.ResolutionMode;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * Full detail of an attempt for the student's solving screen. Unlike
 * {@link AttemptResponse} (lightweight listing DTO), it includes the
 * statement and the reference repository of the challenge.
 */
@SuppressWarnings("PMD.CommentSize")
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class AttemptDetailResponse {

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
     * The statement of the challenge attempted.
     */
    private String statement;

    /**
     * The URL of the challenge's reference Git repository.
     */
    @JsonProperty("challenge_repository_url")
    private String challengeRepositoryUrl;

    /**
     * The commit of the challenge's reference repository.
     */
    @JsonProperty("challenge_version_commit_sha")
    private String challengeVersionCommitSha;

    /**
     * The attempt status ({@code STARTED} or {@code SUBMITTED}).
     */
    private String status;

    /**
     * The attempt creation date and time.
     */
    @JsonProperty("creation_datetime")
    private Instant creationDatetime;

    /**
     * The row id of the variant the attempt was drawn to; equals
     * {@link #practicalChallengeId} when the challenge has no pool.
     */
    @JsonProperty("variant_id")
    private String variantId;

    /**
     * Whether the attempt recorded the statement it started with. When false, an attempt that
     * predates the snapshot, {@link #statement} is the current text and may differ from what the
     * student saw.
     */
    @JsonProperty("statement_frozen")
    private boolean statementFrozen;

    /**
     * The challenge commit recorded when the attempt started; null when it was not recorded.
     */
    @JsonProperty("statement_challenge_sha")
    private String statementChallengeSha;

    /**
     * The mandatory condition the attempt is graded under and the rule version pinned to it. Present only for the
     * challenge types that have one.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonProperty("mandatory_condition")
    private MandatoryConditionView mandatoryCondition;

    /**
     * How the attempt is solved: {@code WORKSPACE} opens the desktop app, {@code INLINE} the browser screen. It is
     * sent so the client opens the right one instead of probing the inline endpoint to learn where the answer lives.
     */
    @JsonProperty("resolution_mode")
    private ResolutionMode resolutionMode;

    /**
     * The type of the practical challenge attempted, so the frontend can decide which solving
     * screen to render without an extra call.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonProperty("challenge_type")
    private ChallengeType challengeType;
}
