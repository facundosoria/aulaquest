package ar.edu.utn.frc.tup.p4.dtos;

import ar.edu.utn.frc.tup.p4.engine.EngineResultStatus;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;

/**
 * Outcome of submitting an attempt: the commit and the evaluation it triggered.
 * @param attemptId the id of the attempt submitted
 * @param status outcome of the evaluation
 * @param commitSha the sha of the commit that stored the student's code
 * @param branch the branch that received the commit
 * @param submissionDatetime the instant the attempt was frozen as submitted
 */
public record SubmitResponse(@JsonProperty("attempt_id") String attemptId, EngineResultStatus status,
        @JsonProperty("commit_sha") String commitSha, String branch,
        @JsonProperty("submission_datetime") Instant submissionDatetime) {
}
