package com.utn.socialnotifications.chat.teacher.broadcast;

import java.util.Optional;
import java.util.UUID;

/**
 * Remembers a broadcast batch so a retry with the same teacher and batch id is not sent twice.
 */
public interface BroadcastIdempotencyStore {

    /**
     * Returns a stored batch that is still valid.
     *
     * @param teacherId teacher who sent it.
     * @param batchId client batch identifier.
     * @return the stored response, if any.
     */
    Optional<BroadcastBatchResponse> find(UUID teacherId, String batchId);

    /**
     * Remembers a batch for later retries.
     *
     * @param teacherId teacher who sent it.
     * @param batchId client batch identifier.
     * @param response result to replay.
     */
    void save(UUID teacherId, String batchId, BroadcastBatchResponse response);
}
