package com.utn.socialnotifications.chat.retention.service;

import com.utn.socialnotifications.chat.retention.dto.ExtendRetentionBatchRequest;
import com.utn.socialnotifications.chat.retention.dto.RetentionBatchResponse;
import com.utn.socialnotifications.chat.retention.model.RetentionStatus;
import java.util.UUID;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/**
 * Service managing admin retention decision batches (HU 5/5 - T01, T02, RF-NFR-10).
 */
@SuppressWarnings("PMD.CommentSize")
public interface RetentionBatchService {

    /**
     * Retrieves a paginated list of retention batches ordered by expiration age (oldest first).
     *
     * @param courseId optional course filter.
     * @param state optional lifecycle state filter (defaults to PENDIENTE_DE_DECISION).
     * @param pageable pagination parameters.
     * @return page of retention batch summaries.
     */
    Page<RetentionBatchResponse> getBatches(UUID courseId, RetentionStatus state, Pageable pageable);

    /**
     * Retrieves batches scoped to the caller's organization before pagination.
     *
     * @param organizationId caller organization.
     * @param courseId optional course filter.
     * @param state optional lifecycle state.
     * @param pageable pagination parameters.
     * @return page of organization-owned batch summaries.
     */
    Page<RetentionBatchResponse> getBatches(
            UUID organizationId, UUID courseId, RetentionStatus state, Pageable pageable);

    /**
     * Reads a batch's persisted owner before a direct lookup or mutation.
     *
     * @param batchId target batch.
     * @return owning organization when the batch exists.
     */
    Optional<UUID> organizationOf(UUID batchId);

    /**
     * Extends the retention period of an entire batch in a single transaction (HU 5/5 - T02).
     *
     * <p>Validates state, future expiration timestamp, and mandatory non-empty reason.
     * Transitions batch and composing channels back to {@link RetentionStatus#VIGENTE},
     * registers immutable audit trails, and enqueues {@code chat.retention.extended} outbox events.</p>
     *
     * @param batchId target batch identifier.
     * @param adminUserId identifier of the executing administrator.
     * @param request extension payload containing new expiration date and reason.
     * @return updated batch response DTO.
     */
    RetentionBatchResponse extendBatch(UUID batchId, UUID adminUserId, ExtendRetentionBatchRequest request);

    /**
     * Requests batch anonymization with explicit confirmation and audits decision (HU 5/5 - T03).
     *
     * <p>Validates explicit confirmation matching batchId and non-empty reason.
     * Transitions batch to {@link RetentionStatus#ANONIMIZACION_EN_CURSO}, registers immutable audit
     * records, and enqueues {@code chat.retention.anonymization.requested} outbox events.</p>
     *
     * @param batchId target batch identifier.
     * @param adminUserId identifier of the executing administrator.
     * @param request anonymization request containing confirmation and reason.
     * @return tracking response with tracking identifier.
     */
    com.utn.socialnotifications.chat.retention.dto.AnonymizationTrackingResponse requestAnonymization(
            UUID batchId,
            UUID adminUserId,
            com.utn.socialnotifications.chat.retention.dto.AnonymizeRetentionBatchRequest request);

    /**
     * Synchronizes expired academic channels and AI messages into decision batches.
     *
     * <p>Can be called asynchronously, on schedule, or triggered explicitly to refresh the decision inbox.</p>
     */
    void syncPendingBatches();
}
