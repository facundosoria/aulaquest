package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

/**
 * Answer to a teacher who asked to put a given-up correction back in the sandbox retry queue.
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@SuppressWarnings("PMD.CommentSize")
public class CorrectionRequeueResponse {

    /**
     * The attempt the correction belongs to.
     */
    @JsonProperty("attempt_id")
    private String attemptId;

    /**
     * The correction that was put back in the queue.
     */
    @JsonProperty("correction_id")
    private UUID correctionId;

    /**
     * The status of the correction now: {@code PARTIAL}, waiting for the sandbox again.
     */
    private String status;

    /**
     * Whether this request changed the correction. It is {@code false} when an earlier request already
     * put it back and it is still waiting, so repeating the request is harmless.
     */
    private boolean requeued;
}
