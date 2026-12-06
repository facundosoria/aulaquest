package ar.edu.utn.frc.tup.p4.assessment.session.web.dto;

import ar.edu.utn.frc.tup.p4.assessment.session.application.DeadlineUploadClaimService.DeadlineUploadClaim;

import com.fasterxml.jackson.annotation.JsonProperty;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.UUID;

/**
 * Deadline upload claim (SES-019). Replays return the same claim.
 *
 * @param uploadId opaque identity of the claim
 * @param uploadUntil end of the sealed commit's upload window
 */
@Schema(description = "Commit reserved by the deadline upload of a paired desktop")
public record DeadlineUploadResponse(
        @JsonProperty("upload_id") UUID uploadId,
        @JsonProperty("upload_until") Instant uploadUntil) {

    /**
     * Gives the response for a reserved commit.
     * @param claim what the claim reserved
     * @return the response
     */
    public static DeadlineUploadResponse from(DeadlineUploadClaim claim) {
        return new DeadlineUploadResponse(claim.uploadId(), claim.uploadUntil());
    }
}
