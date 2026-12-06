package com.utn.socialnotifications.chat.retention.repository;

import com.utn.socialnotifications.chat.model.RetentionClass;
import com.utn.socialnotifications.chat.retention.model.RetentionBatch;
import com.utn.socialnotifications.chat.retention.model.RetentionStatus;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * Spring Data JPA repository for {@link RetentionBatch} entities (HU 5/5 - T01).
 */
@Repository
@SuppressWarnings("PMD.CommentSize")
public interface RetentionBatchRepository extends JpaRepository<RetentionBatch, UUID> {

    /**
     * Finds batches by lifecycle state with pagination.
     *
     * @param state retention status.
     * @param pageable pagination parameters.
     * @return page of matching batches.
     */
    Page<RetentionBatch> findByState(RetentionStatus state, Pageable pageable);

    /**
     * Finds batches in one organization and lifecycle state.
     *
     * @param organizationId owning organization.
     * @param state retention status.
     * @param pageable pagination parameters.
     * @return page of matching batches.
     */
    Page<RetentionBatch> findByOrganizationIdAndState(UUID organizationId, RetentionStatus state, Pageable pageable);

    /**
     * Finds batches by course identifier and lifecycle state with pagination.
     *
     * @param courseId course identifier.
     * @param state retention status.
     * @param pageable pagination parameters.
     * @return page of matching batches.
     */
    Page<RetentionBatch> findByCourseIdAndState(UUID courseId, RetentionStatus state, Pageable pageable);

    /**
     * Finds batches in one organization, course and lifecycle state.
     *
     * @param organizationId owning organization.
     * @param courseId course identifier.
     * @param state retention status.
     * @param pageable pagination parameters.
     * @return page of matching batches.
     */
    Page<RetentionBatch> findByOrganizationIdAndCourseIdAndState(
            UUID organizationId, UUID courseId, RetentionStatus state, Pageable pageable);

    /**
     * Finds batches by course identifier with pagination.
     *
     * @param courseId course identifier.
     * @param pageable pagination parameters.
     * @return page of matching batches.
     */
    Page<RetentionBatch> findByCourseId(UUID courseId, Pageable pageable);

    /**
     * Finds unique batch by course identifier and retention class.
     *
     * @param courseId course identifier.
     * @param retentionClass retention class.
     * @return optional matching batch.
     */
    Optional<RetentionBatch> findByCourseIdAndRetentionClass(UUID courseId, RetentionClass retentionClass);

    /**
     * Finds batches in a given state that expired on or before the given threshold.
     *
     * @param state retention status.
     * @param threshold cutoff instant.
     * @return list of matching batches.
     */
    List<RetentionBatch> findByStateAndRetentionUntilLessThanEqual(RetentionStatus state, Instant threshold);
}
