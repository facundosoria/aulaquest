package com.utn.socialnotifications.chat.retention.service;

import com.utn.socialnotifications.chat.retention.dto.RetentionDecisionResponse;
import com.utn.socialnotifications.chat.retention.model.RetentionDecisionAction;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/**
 * Service querying immutable retention decision audit records (HU 5/5 - T04, BR-01, BR-02).
 */
public interface RetentionDecisionService {

    /**
     * Retrieves a paginated list of retention decisions according to the specified filters.
     *
     * @param courseId optional course identifier filter.
     * @param author optional administrator who executed the decision.
     * @param action optional decision action filter.
     * @param fromDate optional lower bound for execution timestamp (inclusive).
     * @param toDate optional upper bound for execution timestamp (inclusive).
     * @param pageable pagination parameters.
     * @return paginated list of read-only decision responses.
     */
    Page<RetentionDecisionResponse> getDecisions(
            UUID courseId,
            UUID author,
            RetentionDecisionAction action,
            Instant fromDate,
            Instant toDate,
            Pageable pageable
    );

    /**
     * Retrieves organization-scoped decisions with optional filters.
     *
     * @param organizationId caller organization.
     * @param courseId optional course identifier filter.
     * @param author optional administrator who executed the decision.
     * @param action optional decision action filter.
     * @param fromDate optional lower bound for execution timestamp.
     * @param toDate optional upper bound for execution timestamp.
     * @param pageable pagination parameters.
     * @return organization-owned decision responses.
     */
    Page<RetentionDecisionResponse> getDecisions(
            UUID organizationId,
            UUID courseId,
            UUID author,
            RetentionDecisionAction action,
            Instant fromDate,
            Instant toDate,
            Pageable pageable
    );
}
