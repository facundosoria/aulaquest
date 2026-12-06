package ar.edu.utn.frc.tup.p4.assessment.review.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.Map;

/**
 * What the desktop reviewer mode receives when it exchanges a review code.
 *
 * <p>{@code toString} hides the token, so it cannot reach a log by accident.</p>
 *
 * @param reviewToken the token the desktop keeps in memory
 * @param expiresAt moment the token stops working
 * @param reviewPackage the attempt, its frozen commit, its stack and its archive
 */
@SuppressWarnings("PMD.CommentSize")
public record ReviewExchangeResponse(
        @JsonProperty("review_token") String reviewToken,
        @JsonProperty("expires_at") Instant expiresAt,
        @JsonProperty("review_package") ReviewPackagePayload reviewPackage) {

    @Override
    public String toString() {
        return "ReviewExchangeResponse[expiresAt=" + expiresAt + "]";
    }

    /**
     * The attempt under review.
     * @param attemptId the attempt
     * @param submittedSha the frozen commit
     * @param stack the stack of the attempt, exactly as the pairing exchange delivers it
     * @param archive the verified ZIP
     */
    public record ReviewPackagePayload(
            @JsonProperty("attempt_id") String attemptId,
            @JsonProperty("submitted_sha") String submittedSha,
            @JsonProperty("stack") Map<String, Object> stack,
            @JsonProperty("archive") ReviewArchivePayload archive) {
    }

    /**
     * The archive of the frozen submission.
     * @param url gateway path that serves it with the review token
     * @param sha256 SHA-256 of the ZIP
     * @param bytes number of bytes of the ZIP
     */
    public record ReviewArchivePayload(
            @JsonProperty("url") String url,
            @JsonProperty("sha256") String sha256,
            @JsonProperty("bytes") long bytes) {
    }
}
