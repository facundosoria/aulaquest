package ar.edu.utn.frc.tup.p4.assessment.retest.web.dto;

import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestBatch;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * The retest batches of a challenge, the newest first, with the header of each.
 *
 * @param batches the batches
 */
@SuppressWarnings("PMD.CommentSize")
public record RetestBatchListResponse(@JsonProperty("batches") List<RetestBatchResponse> batches) {

    /**
     * Maps the batches to their answer.
     * @param batches the batches
     * @return the answer
     */
    public static RetestBatchListResponse from(List<RetestBatch> batches) {
        return new RetestBatchListResponse(batches.stream().map(RetestBatchResponse::header).toList());
    }
}
